package com.plandi.fund.internal;

import com.plandi.account.AccountService;
import com.plandi.fund.FundAccess;
import com.plandi.fund.FundNotFoundException;
import com.plandi.fund.internal.FundStore.FundRow;
import com.plandi.fund.internal.FundStore.InviteRow;
import com.plandi.fund.internal.FundStore.Kind;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.ErrorResponseException;

/** Quỹ Cặp đôi và link mời (spec/SPEC-fund.md). Token gốc chỉ trả về một lần trong link; DB giữ SHA-256. */
@Service
class InviteService {

    static final Duration INVITE_TTL = Duration.ofDays(7);
    static final int MAX_INVITES_PER_DAY = 10;
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Logger log = LoggerFactory.getLogger(InviteService.class);

    private final FundStore funds;
    private final FundAccess fundAccess;
    private final AccountService accounts;
    private final StringRedisTemplate redis;
    private final Clock clock;

    InviteService(
            FundStore funds, FundAccess fundAccess, AccountService accounts, StringRedisTemplate redis, Clock clock) {
        this.funds = funds;
        this.fundAccess = fundAccess;
        this.accounts = accounts;
        this.redis = redis;
        this.clock = clock;
    }

    /** Token gốc để ghép vào link; chỉ có ở đây, không lưu. */
    record NewInvite(long fundId, String token, Instant expiresAt) {}

    record InvitePreview(String inviterDisplayName, Instant expiresAt) {}

    @Transactional
    NewInvite createCoupleFund(long accountId) {
        if (funds.activeFundOf(accountId, Kind.COUPLE).isPresent()) {
            throw conflict("ALREADY_IN_COUPLE", "Bạn đang dùng một ngân sách chung khác.");
        }
        long fundId = funds.createFund(Kind.COUPLE);
        try {
            funds.addMember(fundId, accountId, Kind.COUPLE);
        } catch (DuplicateKeyException raceOnSecondCoupleFund) {
            throw conflict("ALREADY_IN_COUPLE", "Bạn đang dùng một ngân sách chung khác.");
        }
        NewInvite invite = issue(fundId, accountId);
        log.info("couple fund created fundId={} accountId={}", fundId, accountId);
        return invite;
    }

    @Transactional
    NewInvite renew(long accountId, long fundId) {
        fundAccess.requireMember(accountId, fundId);
        FundRow fund = funds.lock(fundId).orElseThrow(FundNotFoundException::new);
        if (fund.kind() != Kind.COUPLE) {
            throw problem(HttpStatus.BAD_REQUEST, null, "Ngân sách cá nhân không mời người khác được.");
        }
        if (funds.activeMemberIds(fundId).size() >= 2) {
            throw conflict("FUND_FULL", "Ngân sách chung đã đủ hai người.");
        }
        funds.revokeOpenInvites(fundId, clock.instant());
        return issue(fundId, accountId);
    }

    @Transactional
    void revoke(long accountId, long fundId) {
        fundAccess.requireMember(accountId, fundId);
        funds.revokeOpenInvites(fundId, clock.instant());
    }

    // Không readOnly: Postgres không cho SELECT ... FOR UPDATE trong transaction chỉ đọc.
    @Transactional
    InvitePreview preview(String token) {
        InviteRow invite = usableInvite(token);
        return new InvitePreview(accounts.find(invite.createdBy()).displayName(), invite.expiresAt());
    }

    @Transactional
    long accept(long accountId, String token) {
        InviteRow invite = usableInvite(token);
        if (invite.createdBy() == accountId) {
            throw conflict("SELF_INVITE", "Đây là link bạn tự tạo. Hãy gửi nó cho người yêu.");
        }
        FundRow fund = funds.lock(invite.fundId()).orElseThrow(FundNotFoundException::new);
        if (!"ACTIVE".equals(fund.status())) {
            throw conflict("FUND_CLOSED", "Ngân sách chung này đã đóng.");
        }
        if (funds.activeMemberIds(fund.id()).size() >= 2) {
            throw conflict("FUND_FULL", "Ngân sách chung này đã đủ hai người.");
        }
        if (funds.activeFundOf(accountId, Kind.COUPLE).isPresent()) {
            throw conflict(
                    "ALREADY_IN_COUPLE", "Bạn đang dùng một ngân sách chung khác. Rời nó trước rồi mở lại link.");
        }
        try {
            funds.addMember(fund.id(), accountId, Kind.COUPLE);
        } catch (DuplicateKeyException raceOnSecondCoupleFund) {
            throw conflict("ALREADY_IN_COUPLE", "Bạn đang dùng một ngân sách chung khác.");
        }
        funds.markInviteUsed(invite.id(), accountId, clock.instant());
        log.info("invite accepted fundId={} accountId={}", fund.id(), accountId);
        return fund.id();
    }

    // Khóa dòng link (FOR UPDATE) nên hai người cùng chấp nhận một link thì người sau thấy INVITE_USED.
    private InviteRow usableInvite(String token) {
        InviteRow invite = funds.lockInvite(hash(token)).orElseThrow(FundNotFoundException::new);
        if (invite.usedAt() != null) {
            throw gone("INVITE_USED", "Link này đã được dùng.");
        }
        if (invite.revokedAt() != null) {
            throw gone("INVITE_REVOKED", "Link này đã bị thu hồi. Nhờ người yêu gửi link mới.");
        }
        if (!clock.instant().isBefore(invite.expiresAt())) {
            throw gone("INVITE_EXPIRED", "Link này đã hết hạn. Nhờ người yêu gửi link mới.");
        }
        return invite;
    }

    private NewInvite issue(long fundId, long accountId) {
        Instant now = clock.instant();
        String key = "invites:" + accountId + ":" + LocalDate.ofInstant(now, VIETNAM);
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, Duration.ofDays(1));
        }
        if (count != null && count > MAX_INVITES_PER_DAY) {
            throw problem(HttpStatus.TOO_MANY_REQUESTS, null, "Mỗi ngày chỉ tạo được 10 link mời. Thử lại ngày mai.");
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = now.plus(INVITE_TTL);
        funds.createInvite(fundId, hash(token), accountId, now, expiresAt);
        return new NewInvite(fundId, token, expiresAt);
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ErrorResponseException conflict(String code, String detail) {
        return problem(HttpStatus.CONFLICT, code, detail);
    }

    private static ErrorResponseException gone(String code, String detail) {
        return problem(HttpStatus.GONE, code, detail);
    }

    private static ErrorResponseException problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        if (code != null) {
            problem.setProperty("code", code);
        }
        return new ErrorResponseException(status, problem, null);
    }
}
