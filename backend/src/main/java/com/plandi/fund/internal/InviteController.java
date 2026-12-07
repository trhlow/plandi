package com.plandi.fund.internal;

import com.plandi.account.CurrentAccount;
import com.plandi.fund.internal.InviteService.InvitePreview;
import com.plandi.fund.internal.InviteService.NewInvite;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1")
class InviteController {

    private final InviteService invites;
    private final CurrentAccount currentAccount;

    InviteController(InviteService invites, CurrentAccount currentAccount) {
        this.invites = invites;
        this.currentAccount = currentAccount;
    }

    record CoupleFundCreated(long fundId, String inviteUrl, Instant expiresAt) {}

    record InviteLink(String inviteUrl, Instant expiresAt) {}

    record Accepted(long fundId) {}

    @PostMapping("/funds/couple")
    @ResponseStatus(HttpStatus.CREATED)
    CoupleFundCreated createCoupleFund() {
        NewInvite invite = invites.createCoupleFund(currentAccount.id());
        return new CoupleFundCreated(invite.fundId(), url(invite), invite.expiresAt());
    }

    @PostMapping("/funds/{id}/invites")
    @ResponseStatus(HttpStatus.CREATED)
    InviteLink renew(@PathVariable long id) {
        NewInvite invite = invites.renew(currentAccount.id(), id);
        return new InviteLink(url(invite), invite.expiresAt());
    }

    @DeleteMapping("/funds/{id}/invites")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@PathVariable long id) {
        invites.revoke(currentAccount.id(), id);
    }

    @GetMapping("/invites/{token}")
    InvitePreview preview(@PathVariable String token) {
        return invites.preview(token);
    }

    @PostMapping("/invites/{token}/accept")
    Accepted accept(@PathVariable String token) {
        return new Accepted(invites.accept(currentAccount.id(), token));
    }

    // Token nằm sau "#": trình duyệt không gửi phần này lên server, nên không vào log của Cloudflare hay Tomcat.
    private static String url(NewInvite invite) {
        return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString() + "/#/moi/" + invite.token();
    }
}
