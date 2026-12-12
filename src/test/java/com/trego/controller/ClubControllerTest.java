package com.trego.controller;

import com.trego.config.SecurityConfig;
import com.trego.dto.billing.ClubDto;
import com.trego.service.BillingException;
import com.trego.service.ClubService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ClubController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "cors.allowed-origins=http://localhost:3000")
class ClubControllerTest extends SecuredControllerTestBase {

    @Autowired MockMvc mvc;
    @MockBean ClubService clubService;

    private static ClubDto ownerView() {
        return new ClubDto("club-1", "Lakeside Runners", "alice", "OWNER", 1, List.of("alice"), "ABCD2345",
                false, Instant.parse("2026-12-12T00:00:00Z"));
    }

    @Test
    void clubEndpointsRequireAuth() throws Exception {
        mvc.perform(get("/clubs/mine")).andExpect(status().isUnauthorized());
        mvc.perform(post("/clubs").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/clubs/join").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createReturns201() throws Exception {
        when(clubService.create(argThat(u -> "alice".equals(u.getId())), eq("Lakeside Runners"))).thenReturn(ownerView());
        mvc.perform(post("/clubs").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Lakeside Runners\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value("club-1"))
                .andExpect(jsonPath("$.data.joinCode").value("ABCD2345"))
                .andExpect(jsonPath("$.data.role").value("OWNER"));
    }

    @Test
    void invalidNameIs400() throws Exception {
        when(clubService.create(any(), any()))
                .thenThrow(new BillingException(HttpStatus.BAD_REQUEST, "INVALID_CLUB_NAME", "bad"));
        mvc.perform(post("/clubs").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_CLUB_NAME"));
    }

    @Test
    void mineAndGet() throws Exception {
        when(clubService.listMine(any())).thenReturn(List.of(ownerView()));
        when(clubService.get(any(), eq("club-1"))).thenReturn(ownerView());
        when(clubService.get(any(), eq("nope")))
                .thenThrow(new BillingException(HttpStatus.NOT_FOUND, "CLUB_NOT_FOUND", "Club not found"));
        mvc.perform(get("/clubs/mine").with(authenticatedAs("alice")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].name").value("Lakeside Runners"));
        mvc.perform(get("/clubs/club-1").with(authenticatedAs("alice"))).andExpect(status().isOk());
        mvc.perform(get("/clubs/nope").with(authenticatedAs("alice")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error.code").value("CLUB_NOT_FOUND"));
    }

    @Test
    void joinWithCode() throws Exception {
        ClubDto memberView = new ClubDto("club-1", "Lakeside Runners", "alice", "MEMBER", 2, null, null, true, null);
        when(clubService.join(argThat(u -> "bob".equals(u.getId())), eq("ABCD2345"))).thenReturn(memberView);
        mvc.perform(post("/clubs/join").with(authenticatedAs("bob"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"ABCD2345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("MEMBER"))
                .andExpect(jsonPath("$.data.joinCode").doesNotExist())
                .andExpect(jsonPath("$.data.subscriptionActive").value(true));
    }

    @Test
    void removeMember() throws Exception {
        mvc.perform(delete("/clubs/club-1/members/bob").with(authenticatedAs("alice")))
                .andExpect(status().isOk());
        verify(clubService).removeMember(argThat(u -> "alice".equals(u.getId())), eq("club-1"), eq("bob"));

        doThrow(new BillingException(HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER", "owner only"))
                .when(clubService).removeMember(argThat(u -> "bob".equals(u.getId())), eq("club-1"), eq("carol"));
        mvc.perform(delete("/clubs/club-1/members/carol").with(authenticatedAs("bob")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("NOT_CLUB_OWNER"));
    }

    @Test
    void ownerRotatesJoinCode() throws Exception {
        ClubDto rotated = new ClubDto("club-1", "Lakeside Runners", "alice", "OWNER", 1, List.of("alice"), "WXYZ6789",
                false, Instant.parse("2026-12-12T00:00:00Z"));
        when(clubService.rotateJoinCode(argThat(u -> "alice".equals(u.getId())), eq("club-1"))).thenReturn(rotated);
        mvc.perform(post("/clubs/club-1/join-code").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.joinCode").value("WXYZ6789"));
        mvc.perform(post("/clubs/club-1/join-code")).andExpect(status().isUnauthorized());
    }
}
