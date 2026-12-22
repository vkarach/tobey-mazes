package sk.tuke.gamestudio.server;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import sk.tuke.gamestudio.service.EmailSendService;
import sk.tuke.gamestudio.service.SessionService;
import sk.tuke.gamestudio.service.UserService;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = TobeyMazesServer.class)
@AutoConfigureMockMvc
@ActiveProfiles("server")
@Transactional
class AccountWebTest {
    private static final AtomicInteger NEXT_IP = new AtomicInteger();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserService userService;
    @Autowired
    private SessionService sessionService;
    @MockitoBean
    private EmailSendService emailSendService;

    private final String name = "u" + UUID.randomUUID().toString().substring(0, 12);
    private final String email = name + "@example.com";
    private final String password = "secret-1";
    private String ip;

    @BeforeEach
    void setUp() {
        ip = "10.0.0." + NEXT_IP.incrementAndGet();
    }

    @Test
    void registrationNeedsTheEmailedCodeAndSetsSafeCookies() throws Exception {
        requestCode();
        confirm(wrong(sentCode())).andExpect(jsonPath("$.error").value("Wrong code"));

        MvcResult result = confirm(sentCode())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Secure")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("SameSite=Lax")))
                .andReturn();

        assertNotNull(result.getResponse().getCookie("remember_token"));
        assertTrue(userService.userExists(name));
    }

    @Test
    void fiveWrongCodesInvalidateTheRightOne() throws Exception {
        requestCode();
        for (int i = 0; i < 5; i++) confirm(wrong(sentCode()));

        confirm(sentCode()).andExpect(jsonPath("$.error").exists());
        assertFalse(userService.userExists(name));
    }

    @Test
    void aNewCodeReplacesTheOldOne() throws Exception {
        requestCode();
        int first = sentCode();
        requestCode();
        if (first != sentCode()) confirm(first).andExpect(jsonPath("$.error").value("Wrong code"));
        confirm(sentCode()).andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void emailListsAndTakenEmailsAreNotMailed() throws Exception {
        register();
        clearInvocations(emailSendService);

        mvc.perform(web("/profile/register/ajax").param("username", "other1").param("password", password)
                .param("email", "a@example.com,b@example.com")).andExpect(jsonPath("$.error").value("Invalid email"));
        mvc.perform(post("/api/auth/send-email-code").with(from()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}")).andExpect(status().isConflict());

        verifyNoInteractions(emailSendService);
    }

    @Test
    void codesPerEmailAreLimited() throws Exception {
        for (int i = 0; i < 5; i++) requestCode();
        mvc.perform(web("/profile/register/ajax").param("username", name).param("password", password)
                .param("email", email)).andExpect(jsonPath("$.error").value("Too many attempts, try again later"));
        verify(emailSendService, times(5)).sendCode(eq(email), anyInt());
    }

    @Test
    void loginErrorsLookTheSameAndAreLimited() throws Exception {
        register();
        mvc.perform(login("nobody-" + name, password)).andExpect(jsonPath("$.error").value("Wrong name or password"));
        for (int i = 0; i < 5; i++) {
            mvc.perform(login(name, "nope")).andExpect(jsonPath("$.error").value("Wrong name or password"));
        }
        mvc.perform(login(name, password)).andExpect(jsonPath("$.error").value("Too many attempts, try again later"));
    }

    @Test
    void logoutRevokesTheTokenEverywhere() throws Exception {
        String token = register();
        MockHttpSession first = loggedInSession();
        MockHttpSession second = loggedInSession();

        mvc.perform(web("/profile/logout").session(first)).andExpect(jsonPath("$.ok").value(true));

        assertTrue(sessionService.sessionTokenExpired(token));
        mvc.perform(web("/profile/change-password/request").session(second))
                .andExpect(jsonPath("$.error").value("Not logged in"));
        mvc.perform(web("/profile/change-password/request").cookie(new Cookie("remember_token", token)))
                .andExpect(jsonPath("$.error").value("Not logged in"));
    }

    @Test
    void passwordChangeOverTheApiHashesOnTheServerAndRotatesTheToken() throws Exception {
        String token = register();
        mvc.perform(post("/api/auth/send-password-change-code").with(from()).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        String fresh = mvc.perform(post("/api/auth/change-password-with-code").with(from())
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + sentCode() + "\",\"newPassword\":\"another-1\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertNotEquals(token, fresh);
        assertTrue(sessionService.sessionTokenExpired(token));
        assertFalse(sessionService.sessionTokenExpired(fresh));
        mvc.perform(login(name, "another-1")).andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void internalEndpointsAreGone() throws Exception {
        String bearer = "Bearer " + register();
        int id = userService.getUserIdByName(name);
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                get("/api/users/" + id + "/password"),
                post("/api/users/create"),
                post("/api/users/" + id + "/password/change"),
                get("/api/emails/" + email + "/code"),
                put("/api/levels/1").param("levelName", "x")
        }) {
            int status = mvc.perform(request.with(from()).header("Authorization", bearer)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn().getResponse().getStatus();
            assertTrue(status == 404 || status == 405, "status " + status);
        }
    }

    @Test
    void crossSitePostsAreRefused() throws Exception {
        mvc.perform(web("/profile/logout").header("Sec-Fetch-Site", "same-site")).andExpect(status().isForbidden());
        mvc.perform(web("/profile/logout").header("Origin", "https://evil.example")).andExpect(status().isForbidden());
        mvc.perform(web("/profile/logout").header("Sec-Fetch-Site", "same-origin")).andExpect(status().isOk());
    }

    @Test
    void reviewsAreBoundToTheTokenUserAndValidated() throws Exception {
        String bearer = "Bearer " + register();
        int id = userService.getUserIdByName(name);
        mvc.perform(put("/api/users/" + id + "/review").with(from()).header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":1,\"rating\":4,\"comment\":\"ok\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/users/" + id + "/review").with(from())).andExpect(jsonPath("$.rating").value(4));
        mvc.perform(put("/api/users/" + id + "/review").with(from()).header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":99,\"comment\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    private RequestPostProcessor from() {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private MockHttpServletRequestBuilder web(String path) {
        return post(path).with(from());
    }

    private MockHttpServletRequestBuilder login(String user, String pass) {
        return web("/profile/login/ajax").param("username", user).param("password", pass);
    }

    private void requestCode() throws Exception {
        mvc.perform(web("/profile/register/ajax").param("username", name).param("password", password)
                .param("email", email)).andExpect(jsonPath("$.ok").value(true));
    }

    private org.springframework.test.web.servlet.ResultActions confirm(int code) throws Exception {
        return mvc.perform(web("/profile/confirm/ajax").param("username", name).param("password", password)
                .param("email", email).param("userCode", String.valueOf(code)));
    }

    private int sentCode() {
        ArgumentCaptor<Integer> code = ArgumentCaptor.forClass(Integer.class);
        verify(emailSendService, atLeastOnce()).sendCode(eq(email), code.capture());
        return code.getValue();
    }

    private static int wrong(int code) {
        return code == 999999 ? 100000 : code + 1;
    }

    private String register() throws Exception {
        requestCode();
        return confirm(sentCode()).andReturn().getResponse().getCookie("remember_token").getValue();
    }

    private MockHttpSession loggedInSession() throws Exception {
        return (MockHttpSession) mvc.perform(login(name, password)).andExpect(jsonPath("$.ok").value(true))
                .andReturn().getRequest().getSession();
    }
}
