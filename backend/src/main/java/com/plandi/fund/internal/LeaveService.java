package com.plandi.fund.internal;

import com.plandi.fund.FundAccess;
import com.plandi.fund.FundClosed;
import com.plandi.fund.FundNotFoundException;
import com.plandi.fund.internal.FundStore.Kind;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.ErrorResponseException;

/** Luồng rời quỹ Cặp đôi (spec/SPEC-fund.md, mục Rời quỹ): một người rời thì quỹ đóng với cả hai. */
@Service
class LeaveService {

    private static final Logger log = LoggerFactory.getLogger(LeaveService.class);

    private final FundStore funds;
    private final FundAccess fundAccess;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    LeaveService(FundStore funds, FundAccess fundAccess, ApplicationEventPublisher events, Clock clock) {
        this.funds = funds;
        this.fundAccess = fundAccess;
        this.events = events;
        this.clock = clock;
    }

    // Khóa quỹ trước rồi mới kiểm tra quyền: hai người cùng bấm rời thì người sau nhận 404 thay vì đóng quỹ lần hai.
    @Transactional
    void leave(long accountId, long fundId) {
        FundStore.FundRow fund = funds.lock(fundId).orElseThrow(FundNotFoundException::new);
        fundAccess.requireMember(accountId, fundId);
        if (fund.kind() == Kind.PERSONAL) {
            throw new ErrorResponseException(
                    HttpStatus.BAD_REQUEST,
                    ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Ngân sách cá nhân không rời được."),
                    null);
        }
        close(fundId);
    }

    /** Xóa tài khoản gọi trước khi xóa dữ liệu: người đang ở quỹ Cặp đôi thì quỹ đóng như khi bấm rời. */
    @Transactional
    void leaveCoupleFundOf(long accountId) {
        funds.activeFundOf(accountId, Kind.COUPLE).ifPresent(fundId -> {
            funds.lock(fundId);
            close(fundId);
        });
    }

    private void close(long fundId) {
        Instant now = clock.instant();
        List<Long> formerMembers = funds.close(fundId, now);
        funds.revokeOpenInvites(fundId, now);
        events.publishEvent(new FundClosed(fundId, formerMembers));
        log.info("couple fund closed fundId={}", fundId);
    }
}
