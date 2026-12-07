package com.plandi.fund.internal;

import com.plandi.fund.FundDeleted;
import com.plandi.privacy.PersonalDataHandler;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Xuất và xóa dữ liệu của fund (spec/SPEC-fund.md, mục Quyền riêng tư). Chạy trước consent và account. */
@Component
class FundDataHandler implements PersonalDataHandler {

    private final FundStore funds;
    private final LeaveService leaveService;
    private final ApplicationEventPublisher events;

    FundDataHandler(FundStore funds, LeaveService leaveService, ApplicationEventPublisher events) {
        this.funds = funds;
        this.leaveService = leaveService;
        this.events = events;
    }

    @Override
    public String section() {
        return "funds";
    }

    record FundExport(List<FundStore.Membership> memberships, List<FundStore.InviteExport> invitesCreated) {}

    // Không xuất id hay tên người yêu: đó là dữ liệu của người kia.
    @Override
    public Object export(long accountId) {
        return new FundExport(funds.membershipsOf(accountId), funds.invitesCreatedBy(accountId));
    }

    // Quỹ Cặp đôi đóng trước (như khi bấm rời); quỹ còn dòng thành viên cũ của người yêu thì giữ lại làm lưu trữ của
    // họ.
    @Override
    public void delete(long accountId) {
        leaveService.leaveCoupleFundOf(accountId);
        List<Long> fundIds = funds.fundIdsOf(accountId);
        funds.deleteInvitesOf(accountId);
        funds.deleteMemberships(accountId);
        for (long emptyFund : funds.withoutMembers(fundIds)) {
            events.publishEvent(new FundDeleted(emptyFund));
            funds.deleteFund(emptyFund);
        }
    }

    @Override
    public int deleteOrder() {
        return 80;
    }
}
