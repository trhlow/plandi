package com.plandi.fund;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.plandi.MutableClock;
import com.plandi.TestcontainersConfiguration;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
class CoupleFundTest {

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MutableClock clock;

    @Autowired
    FundAccess fundAccess;

    @Autowired
    FundQuery fundQuery;

    @Autowired
    ApplicationEvents events;

    record User(long id, Cookie session) {}

    record Couple(long fundId, String token) {}

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    User register(String displayName) throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        Cookie session = mvc.perform(post("/api/v1/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"matkhau-123","displayName":"%s","area":"TRUNG_TAM","adultConfirmed":true}
                                """.formatted(email, displayName)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getCookie("SESSION");
        long id = jdbc.queryForObject("SELECT id FROM account WHERE email = ?", Long.class, email);
        return new User(id, session);
    }

    User register() throws Exception {
        return register("An");
    }

    Couple createCouple(User user) throws Exception {
        String json = mvc.perform(post("/api/v1/funds/couple").with(csrf()).cookie(user.session()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expiresAt").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return new Couple(((Number) JsonPath.read(json, "$.fundId")).longValue(), tokenOf(json));
    }

    String renew(User user, long fundId) throws Exception {
        return tokenOf(mvc.perform(post("/api/v1/funds/" + fundId + "/invites")
                        .with(csrf())
                        .cookie(user.session()))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString());
    }

    static String tokenOf(String json) {
        String url = JsonPath.read(json, "$.inviteUrl");
        assertThat(url).contains("/#/moi/");
        return url.substring(url.indexOf("/#/moi/") + "/#/moi/".length());
    }

    ResultActions accept(User user, String token) throws Exception {
        return mvc.perform(
                post("/api/v1/invites/" + token + "/accept").with(csrf()).cookie(user.session()));
    }

    // fund #2
    @Test
    void creatingACoupleFundGivesAFundAndAnInviteButOnlyOnce() throws Exception {
        User a = register();
        Couple couple = createCouple(a);

        assertThat(fundQuery.activeCoupleFundOf(a.id())).contains(couple.fundId());
        fundAccess.requireMember(a.id(), couple.fundId());
        mvc.perform(get("/api/v1/funds").cookie(a.session()))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].kind").value("COUPLE"))
                .andExpect(jsonPath("$[1].memberCount").value(1))
                .andExpect(jsonPath("$[1].partnerDisplayName").doesNotExist());
        mvc.perform(post("/api/v1/funds/couple").with(csrf()).cookie(a.session()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_IN_COUPLE"));
    }

    // fund #3
    @Test
    void acceptingAValidInviteMakesBothMembers() throws Exception {
        User a = register("An");
        User b = register("Bình");
        Couple couple = createCouple(a);

        mvc.perform(get("/api/v1/invites/" + couple.token()).cookie(b.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inviterDisplayName").value("An"))
                .andExpect(jsonPath("$.expiresAt").exists());
        accept(b, couple.token())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fundId").value(couple.fundId()));

        fundAccess.requireMember(a.id(), couple.fundId());
        fundAccess.requireMember(b.id(), couple.fundId());
        assertThat(fundQuery.activeMemberIds(couple.fundId())).containsExactly(a.id(), b.id());
        mvc.perform(get("/api/v1/funds").cookie(a.session()))
                .andExpect(jsonPath("$[1].memberCount").value(2))
                .andExpect(jsonPath("$[1].partnerDisplayName").value("Bình"));
        mvc.perform(get("/api/v1/funds").cookie(b.session()))
                .andExpect(jsonPath("$[1].partnerDisplayName").value("An"));
    }

    // fund #4
    @Test
    void expiredUsedRevokedAndUnknownLinksAreRefused() throws Exception {
        User a = register();
        User b = register();
        User c = register();

        Couple expiring = createCouple(a);
        clock.advance(Duration.ofDays(7).plusSeconds(1));
        accept(b, expiring.token())
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_EXPIRED"));
        mvc.perform(get("/api/v1/invites/" + expiring.token()).cookie(b.session()))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_EXPIRED"));
        clock.reset();

        String revoked = expiring.token();
        String current = renew(a, expiring.fundId());
        accept(b, revoked)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_REVOKED"));

        accept(b, current).andExpect(status().isOk());
        accept(c, current)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_USED"));

        accept(c, "khong-co-link-nay").andExpect(status().isNotFound());
    }

    @Test
    void deletingTheInviteRevokesIt() throws Exception {
        User a = register();
        User b = register();
        Couple couple = createCouple(a);

        mvc.perform(delete("/api/v1/funds/" + couple.fundId() + "/invites")
                        .with(csrf())
                        .cookie(a.session()))
                .andExpect(status().isNoContent());

        accept(b, couple.token())
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_REVOKED"));
    }

    // fund #5
    @Test
    void selfInviteSecondCoupleAndFullFundAreConflicts() throws Exception {
        User a = register();
        User b = register();
        User c = register();
        Couple ofA = createCouple(a);
        createCouple(c);

        accept(a, ofA.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SELF_INVITE"));
        accept(c, ofA.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_IN_COUPLE"));

        accept(b, ofA.token()).andExpect(status().isOk());
        mvc.perform(post("/api/v1/funds/" + ofA.fundId() + "/invites")
                        .with(csrf())
                        .cookie(a.session()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FUND_FULL"));
    }

    // fund #6 (endpoint mới): người ngoài quỹ Cặp đôi, và người yêu với quỹ Cá nhân của nhau, đều nhận 404
    @Test
    void outsidersAndPartnersCannotTouchFundsThatAreNotTheirs() throws Exception {
        User a = register();
        User b = register();
        User outsider = register();
        Couple couple = createCouple(a);
        accept(b, couple.token()).andExpect(status().isOk());
        createCouple(outsider);
        long personalOfA = fundQuery.personalFundOf(a.id());

        record Probe(User caller, long fundId) {}
        for (Probe probe : List.of(new Probe(outsider, couple.fundId()), new Probe(b, personalOfA))) {
            String base = "/api/v1/funds/" + probe.fundId();
            Cookie session = probe.caller().session();
            mvc.perform(get(base).cookie(session)).andExpect(status().isNotFound());
            mvc.perform(post(base + "/invites").with(csrf()).cookie(session)).andExpect(status().isNotFound());
            mvc.perform(delete(base + "/invites").with(csrf()).cookie(session)).andExpect(status().isNotFound());
            mvc.perform(post(base + "/leave").with(csrf()).cookie(session)).andExpect(status().isNotFound());
        }
    }

    @Test
    void personalFundHasNoInvites() throws Exception {
        User a = register();
        long personal = fundQuery.personalFundOf(a.id());

        mvc.perform(post("/api/v1/funds/" + personal + "/invites").with(csrf()).cookie(a.session()))
                .andExpect(status().isBadRequest());
    }

    // fund #10
    @Test
    void databaseKeepsOnlyTheHashOfTheToken() throws Exception {
        User a = register();
        Couple couple = createCouple(a);
        String hash = HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(couple.token().getBytes(StandardCharsets.UTF_8)));

        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM fund_invite WHERE token_hash = ?", Integer.class, couple.token()))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fund_invite WHERE token_hash = ?", Integer.class, hash))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM fund_invite WHERE fund_id = ? AND row(fund_invite.*)::text LIKE ?",
                        Integer.class,
                        couple.fundId(),
                        "%" + couple.token() + "%"))
                .isZero();
    }

    // fund #12
    @Test
    void twoPeopleAcceptingTheSameLinkAtOnceOnlyOneGetsIn() throws Exception {
        User a = register();
        User b = register();
        User c = register();
        Couple couple = createCouple(a);

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> first = pool.submit(() -> {
                start.await();
                return accept(b, couple.token()).andReturn().getResponse().getStatus();
            });
            Future<Integer> second = pool.submit(() -> {
                start.await();
                return accept(c, couple.token()).andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 410);
        }
        assertThat(fundQuery.activeMemberIds(couple.fundId())).hasSize(2);
    }

    @Test
    void atMostTenLinksPerDay() throws Exception {
        User a = register();
        Couple couple = createCouple(a);
        for (int i = 0; i < 9; i++) {
            renew(a, couple.fundId());
        }

        mvc.perform(post("/api/v1/funds/" + couple.fundId() + "/invites")
                        .with(csrf())
                        .cookie(a.session()))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void exportListsInvitesAndDeletionLeavesNoInviteRowsForThatAccount() throws Exception {
        User a = register();
        User b = register();
        Couple couple = createCouple(a);
        accept(b, couple.token()).andExpect(status().isOk());

        String export = mvc.perform(get("/api/v1/me/export").cookie(a.session()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat((List<?>) JsonPath.read(export, "$.sections.funds.invitesCreated"))
                .hasSize(1);
        assertThat(export).doesNotContain(couple.token());

        mvc.perform(delete("/api/v1/me")
                        .with(csrf())
                        .cookie(b.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"matkhau-123\"}"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM fund_invite WHERE used_by_account_id = ? OR created_by_account_id = ?",
                        Integer.class,
                        b.id(),
                        b.id()))
                .isZero();
    }

    ResultActions leave(User user, long fundId) throws Exception {
        return mvc.perform(
                post("/api/v1/funds/" + fundId + "/leave").with(csrf()).cookie(user.session()));
    }

    Couple together(User a, User b) throws Exception {
        Couple couple = createCouple(a);
        accept(b, couple.token()).andExpect(status().isOk());
        return couple;
    }

    // fund #7
    @Test
    void leavingClosesTheFundForBoth() throws Exception {
        User a = register();
        User b = register();
        Couple couple = together(a, b);

        leave(b, couple.fundId()).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT status FROM fund WHERE id = ?", String.class, couple.fundId()))
                .isEqualTo("CLOSED");
        assertThat(events.stream(FundClosed.class))
                .containsExactly(new FundClosed(couple.fundId(), List.of(a.id(), b.id())));
        for (User user : List.of(a, b)) {
            assertThatThrownBy(() -> fundAccess.requireMember(user.id(), couple.fundId()))
                    .isInstanceOf(FundNotFoundException.class);
            fundAccess.requireArchiveAccess(user.id(), couple.fundId());
            mvc.perform(get("/api/v1/funds").cookie(user.session()))
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].kind").value("PERSONAL"));
        }
        leave(a, couple.fundId()).andExpect(status().isNotFound());
    }

    @Test
    void leavingRevokesTheOpenLinkAndOutsidersHaveNoArchiveAccess() throws Exception {
        User a = register();
        User b = register();
        Couple couple = createCouple(a);

        leave(a, couple.fundId()).andExpect(status().isNoContent());

        accept(b, couple.token())
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_REVOKED"));
        assertThatThrownBy(() -> fundAccess.requireArchiveAccess(b.id(), couple.fundId()))
                .isInstanceOf(FundNotFoundException.class);
        long personalOfA = fundQuery.personalFundOf(a.id());
        assertThatThrownBy(() -> fundAccess.requireArchiveAccess(a.id(), personalOfA))
                .isInstanceOf(FundNotFoundException.class);
    }

    // fund #8
    @Test
    void afterLeavingBothCanStartANewCoupleFund() throws Exception {
        User a = register();
        User b = register();
        Couple old = together(a, b);
        leave(a, old.fundId()).andExpect(status().isNoContent());

        Couple again = together(b, a);

        assertThat(again.fundId()).isNotEqualTo(old.fundId());
        assertThat(fundQuery.activeMemberIds(again.fundId())).containsExactly(b.id(), a.id());
    }

    // privacy #6 khi người bị xóa đang ở quỹ Cặp đôi: quỹ đóng, người yêu giữ lưu trữ, không còn dòng nào của người bị
    // xóa
    @Test
    void deletingAnAccountInACoupleFundClosesItAndLeavesNoRows() throws Exception {
        User a = register();
        User b = register();
        withClosedCoupleFunds(a);
        Couple couple = together(a, b);

        mvc.perform(delete("/api/v1/me")
                        .with(csrf())
                        .cookie(a.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"matkhau-123\"}"))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT status FROM fund WHERE id = ?", String.class, couple.fundId()))
                .isEqualTo("CLOSED");
        fundAccess.requireArchiveAccess(b.id(), couple.fundId());
        for (Map<String, Object> column :
                jdbc.queryForList("SELECT table_name, column_name FROM information_schema.columns"
                        + " WHERE table_schema = 'public' AND column_name LIKE '%account_id'")) {
            assertThat(jdbc.queryForObject(
                            "SELECT count(*) FROM \"%s\" WHERE \"%s\" = ?"
                                    .formatted(column.get("table_name"), column.get("column_name")),
                            Integer.class,
                            a.id()))
                    .as("%s.%s", column.get("table_name"), column.get("column_name"))
                    .isZero();
        }
    }

    // Hai quỹ Cặp đôi đã đóng: một quỹ vào bằng link của người khác, một quỹ tự tạo link rồi rời khi chưa ai vào.
    void withClosedCoupleFunds(User user) throws Exception {
        User other = register();
        Couple old = together(other, user);
        leave(user, old.fundId()).andExpect(status().isNoContent());
        Couple mine = createCouple(user);
        leave(user, mine.fundId()).andExpect(status().isNoContent());
    }
}
