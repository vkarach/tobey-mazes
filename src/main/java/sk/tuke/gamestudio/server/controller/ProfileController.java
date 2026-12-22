package sk.tuke.gamestudio.server.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import sk.tuke.gamestudio.entity.User;
import sk.tuke.gamestudio.game.logicalmazes.core.Level;
import sk.tuke.gamestudio.server.account.AccountException;
import sk.tuke.gamestudio.server.account.AccountService;
import sk.tuke.gamestudio.server.account.AccountSession;
import sk.tuke.gamestudio.server.security.RememberMeInterceptor;
import sk.tuke.gamestudio.service.BestResultService;
import sk.tuke.gamestudio.service.UserService;

import java.util.Map;

@Controller
@RequestMapping("/profile")
public class ProfileController {
    private final WebGameSession session;
    private final UserService userService;
    private final BestResultService bestResultService;
    private final AccountService accountService;

    public ProfileController(
            WebGameSession session,
            UserService userService,
            BestResultService bestResultService,
            AccountService accountService
    ) {
        this.session = session;
        this.userService = userService;
        this.bestResultService = bestResultService;
        this.accountService = accountService;
    }

    @GetMapping
    public String profile(Model model) {
        User user = session.getCurrentUser();
        model.addAttribute("user", user);
        if (user != null) {
            Integer score = bestResultService.getBestOverallScore(user.getId());
            model.addAttribute("overallScore", score != null ? score : 0);
            model.addAttribute("levelsCompleted", bestResultService.getBestResultsByUserId(user.getId()).size());
            model.addAttribute("levelsTotal", Level.values().length);
            model.addAttribute("rank", bestResultService.getUserLeaderboardPosition(user.getId()));
            model.addAttribute("memberSince", userService.getCreatedAt(user.getId()));
        }
        return "profile";
    }

    @PostMapping("/login/ajax")
    @ResponseBody
    public Map<String, Object> loginAjax(@RequestParam String username,
                                          @RequestParam String password,
                                          HttpServletRequest request,
                                          HttpServletResponse response) {
        startSession(accountService.login(username, password, request.getRemoteAddr()), request, response);
        return Map.of("ok", true);
    }

    @PostMapping("/register/ajax")
    @ResponseBody
    public Map<String, Object> registerAjax(
            @RequestParam String username,
            @RequestParam String password,
            @RequestParam String email,
            HttpServletRequest request
    ) {
        accountService.checkRegistration(username, password, email, request.getRemoteAddr());
        accountService.sendRegistrationCode(email, request.getRemoteAddr());
        return Map.of("ok", true);
    }

    @PostMapping("/confirm/ajax")
    @ResponseBody
    public Map<String, Object> confirmAjax(
            @RequestParam String username,
            @RequestParam String password,
            @RequestParam String email,
            @RequestParam String userCode,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        startSession(
                accountService.register(username, password, email, userCode, request.getRemoteAddr()),
                request, response
        );
        return Map.of("ok", true);
    }

    @PostMapping("/change-password/request")
    @ResponseBody
    public Map<String, Object> changePasswordRequest(HttpServletRequest request) {
        accountService.sendPasswordChangeCode(requireUser().getId(), request.getRemoteAddr());
        return Map.of("ok", true);
    }

    @PostMapping("/change-password/ajax")
    @ResponseBody
    public Map<String, Object> changePasswordAjax(
            @RequestParam String userCode,
            @RequestParam String newPassword,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        User user = requireUser();
        String token = accountService.changePassword(user.getId(), userCode, newPassword);
        startSession(new AccountSession(user, token), request, response);
        return Map.of("ok", true);
    }

    @PostMapping("/logout")
    @ResponseBody
    public Map<String, Object> logout(HttpServletResponse response) {
        User user = session.getCurrentUser();
        if (user != null) accountService.logout(user.getId());
        session.logOut();
        RememberMeInterceptor.clearCookie(response);
        return Map.of("ok", true);
    }

    @ExceptionHandler(AccountException.class)
    @ResponseBody
    public Map<String, Object> handle(AccountException e) {
        return Map.of("error", e.getMessage());
    }

    private User requireUser() {
        User user = session.getCurrentUser();
        if (user == null) throw new AccountException(HttpStatus.UNAUTHORIZED, "Not logged in");
        return user;
    }

    private void startSession(AccountSession account, HttpServletRequest request, HttpServletResponse response) {
        request.getSession();
        request.changeSessionId();
        session.logIn(account.user(), account.token());
        RememberMeInterceptor.setCookie(response, account.token());
    }
}
