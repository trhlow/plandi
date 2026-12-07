package com.plandi.fund.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Mọi truy vấn của module fund. Viết SQL thẳng để điều kiện quyền ({@code fund_id}, {@code account_id}, {@code left_at},
 * {@code status}) luôn nhìn thấy được khi đọc lại.
 */
@Repository
public class FundStore {

    public enum Kind {
        PERSONAL,
        COUPLE
    }

    public record FundRow(long id, Kind kind, String status) {}

    public record ActiveFund(long id, Kind kind, int memberCount) {}

    public record Membership(Kind kind, Instant joinedAt, Instant leftAt) {}

    private final JdbcClient jdbc;

    FundStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long createFund(Kind kind) {
        return jdbc.sql("INSERT INTO fund (kind, status) VALUES (:kind, 'ACTIVE') RETURNING id")
                .param("kind", kind.name())
                .query(Long.class)
                .single();
    }

    public void addMember(long fundId, long accountId, Kind kind) {
        jdbc.sql("INSERT INTO fund_member (fund_id, account_id, fund_kind) VALUES (:fundId, :accountId, :kind)")
                .param("fundId", fundId)
                .param("accountId", accountId)
                .param("kind", kind.name())
                .update();
    }

    /** Thành viên hiện tại (chưa rời) của một quỹ đang hoạt động. */
    public boolean isActiveMember(long accountId, long fundId) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM fund_member m JOIN fund f ON f.id = m.fund_id
                            WHERE m.fund_id = :fundId AND m.account_id = :accountId
                              AND m.left_at IS NULL AND f.status = 'ACTIVE')
                        """)
                .param("fundId", fundId)
                .param("accountId", accountId)
                .query(Boolean.class)
                .single();
    }

    public boolean isFormerMemberOfClosed(long accountId, long fundId) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM fund_member m JOIN fund f ON f.id = m.fund_id
                            WHERE m.fund_id = :fundId AND m.account_id = :accountId AND f.status = 'CLOSED')
                        """)
                .param("fundId", fundId)
                .param("accountId", accountId)
                .query(Boolean.class)
                .single();
    }

    /** Đặt {@code left_at} cho mọi thành viên còn lại và đóng quỹ; trả về id các thành viên vừa rời. */
    public List<Long> close(long fundId, Instant now) {
        List<Long> formerMembers = jdbc.sql("""
                        UPDATE fund_member SET left_at = :now
                        WHERE fund_id = :fundId AND left_at IS NULL RETURNING account_id
                        """)
                .param("fundId", fundId)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .list();
        jdbc.sql("UPDATE fund SET status = 'CLOSED', closed_at = :now WHERE id = :fundId")
                .param("fundId", fundId)
                .param("now", Timestamp.from(now))
                .update();
        return formerMembers;
    }

    public Optional<FundRow> find(long fundId) {
        return jdbc.sql("SELECT id, kind, status FROM fund WHERE id = :id")
                .param("id", fundId)
                .query((rs, i) ->
                        new FundRow(rs.getLong("id"), Kind.valueOf(rs.getString("kind")), rs.getString("status")))
                .optional();
    }

    public List<ActiveFund> activeFundsOf(long accountId) {
        return jdbc.sql("""
                        SELECT f.id, f.kind,
                               (SELECT count(*) FROM fund_member x WHERE x.fund_id = f.id AND x.left_at IS NULL) AS members
                        FROM fund f JOIN fund_member m ON m.fund_id = f.id
                        WHERE m.account_id = :accountId AND m.left_at IS NULL AND f.status = 'ACTIVE'
                        ORDER BY f.kind = 'PERSONAL' DESC, f.id
                        """)
                .param("accountId", accountId)
                .query((rs, i) ->
                        new ActiveFund(rs.getLong("id"), Kind.valueOf(rs.getString("kind")), rs.getInt("members")))
                .list();
    }

    public Optional<Long> activeFundOf(long accountId, Kind kind) {
        return jdbc.sql("""
                        SELECT m.fund_id FROM fund_member m JOIN fund f ON f.id = m.fund_id
                        WHERE m.account_id = :accountId AND m.fund_kind = :kind
                          AND m.left_at IS NULL AND f.status = 'ACTIVE'
                        """)
                .param("accountId", accountId)
                .param("kind", kind.name())
                .query(Long.class)
                .optional();
    }

    public List<Long> activeMemberIds(long fundId) {
        return jdbc.sql(
                        "SELECT account_id FROM fund_member WHERE fund_id = :fundId AND left_at IS NULL ORDER BY joined_at")
                .param("fundId", fundId)
                .query(Long.class)
                .list();
    }

    public List<Membership> membershipsOf(long accountId) {
        return jdbc.sql("""
                        SELECT f.kind, m.joined_at, m.left_at
                        FROM fund_member m JOIN fund f ON f.id = m.fund_id
                        WHERE m.account_id = :accountId ORDER BY m.joined_at
                        """)
                .param("accountId", accountId)
                .query((rs, i) -> new Membership(
                        Kind.valueOf(rs.getString("kind")),
                        rs.getTimestamp("joined_at").toInstant(),
                        rs.getTimestamp("left_at") == null
                                ? null
                                : rs.getTimestamp("left_at").toInstant()))
                .list();
    }

    public List<Long> fundIdsOf(long accountId) {
        return jdbc.sql("SELECT fund_id FROM fund_member WHERE account_id = :accountId")
                .param("accountId", accountId)
                .query(Long.class)
                .list();
    }

    public void deleteMemberships(long accountId) {
        jdbc.sql("DELETE FROM fund_member WHERE account_id = :accountId")
                .param("accountId", accountId)
                .update();
    }

    /** Quỹ trong danh sách mà không còn thành viên nào (kể cả thành viên cũ). */
    public List<Long> withoutMembers(List<Long> fundIds) {
        if (fundIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT f.id FROM fund f
                        WHERE f.id IN (:ids) AND NOT EXISTS (SELECT 1 FROM fund_member m WHERE m.fund_id = f.id)
                        """).param("ids", fundIds).query(Long.class).list();
    }

    public void deleteFund(long fundId) {
        jdbc.sql("DELETE FROM fund_invite WHERE fund_id = :id")
                .param("id", fundId)
                .update();
        jdbc.sql("DELETE FROM fund WHERE id = :id").param("id", fundId).update();
    }

    /** Khóa dòng quỹ đến hết transaction, để hai thao tác cùng lúc trên một quỹ chạy lần lượt. */
    public Optional<FundRow> lock(long fundId) {
        return jdbc.sql("SELECT id, kind, status FROM fund WHERE id = :id FOR UPDATE")
                .param("id", fundId)
                .query((rs, i) ->
                        new FundRow(rs.getLong("id"), Kind.valueOf(rs.getString("kind")), rs.getString("status")))
                .optional();
    }

    public record InviteRow(
            long id, long fundId, long createdBy, Instant expiresAt, Instant usedAt, Instant revokedAt) {}

    public record InviteExport(Instant createdAt, Instant expiresAt, Instant usedAt, Instant revokedAt) {}

    public void createInvite(long fundId, String tokenHash, long createdBy, Instant createdAt, Instant expiresAt) {
        jdbc.sql("""
                        INSERT INTO fund_invite (fund_id, token_hash, created_by_account_id, created_at, expires_at)
                        VALUES (:fundId, :tokenHash, :createdBy, :createdAt, :expiresAt)
                        """)
                .param("fundId", fundId)
                .param("tokenHash", tokenHash)
                .param("createdBy", createdBy)
                .param("createdAt", Timestamp.from(createdAt))
                .param("expiresAt", Timestamp.from(expiresAt))
                .update();
    }

    /** Thu hồi link chưa dùng, chưa bị thu hồi của quỹ (kể cả link đã hết hạn, cho gọn). */
    public void revokeOpenInvites(long fundId, Instant now) {
        jdbc.sql("""
                        UPDATE fund_invite SET revoked_at = :now
                        WHERE fund_id = :fundId AND used_at IS NULL AND revoked_at IS NULL
                        """).param("fundId", fundId).param("now", Timestamp.from(now)).update();
    }

    /** Khóa dòng link đến hết transaction: hai người cùng chấp nhận một link thì người sau thấy link đã dùng. */
    public Optional<InviteRow> lockInvite(String tokenHash) {
        return jdbc.sql("""
                        SELECT id, fund_id, created_by_account_id, expires_at, used_at, revoked_at
                        FROM fund_invite WHERE token_hash = :tokenHash FOR UPDATE
                        """)
                .param("tokenHash", tokenHash)
                .query((rs, i) -> new InviteRow(
                        rs.getLong("id"),
                        rs.getLong("fund_id"),
                        rs.getLong("created_by_account_id"),
                        rs.getTimestamp("expires_at").toInstant(),
                        instantOrNull(rs.getTimestamp("used_at")),
                        instantOrNull(rs.getTimestamp("revoked_at"))))
                .optional();
    }

    public void markInviteUsed(long inviteId, long accountId, Instant now) {
        jdbc.sql("UPDATE fund_invite SET used_at = :now, used_by_account_id = :accountId WHERE id = :id")
                .param("id", inviteId)
                .param("accountId", accountId)
                .param("now", Timestamp.from(now))
                .update();
    }

    public List<InviteExport> invitesCreatedBy(long accountId) {
        return jdbc.sql("""
                        SELECT created_at, expires_at, used_at, revoked_at FROM fund_invite
                        WHERE created_by_account_id = :accountId ORDER BY created_at
                        """)
                .param("accountId", accountId)
                .query((rs, i) -> new InviteExport(
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("expires_at").toInstant(),
                        instantOrNull(rs.getTimestamp("used_at")),
                        instantOrNull(rs.getTimestamp("revoked_at"))))
                .list();
    }

    /** Xóa link người này tạo; link người khác tạo mà người này đã dùng thì chỉ bỏ id của họ. */
    public void deleteInvitesOf(long accountId) {
        jdbc.sql("DELETE FROM fund_invite WHERE created_by_account_id = :accountId")
                .param("accountId", accountId)
                .update();
        jdbc.sql("UPDATE fund_invite SET used_by_account_id = NULL WHERE used_by_account_id = :accountId")
                .param("accountId", accountId)
                .update();
    }

    private static Instant instantOrNull(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
