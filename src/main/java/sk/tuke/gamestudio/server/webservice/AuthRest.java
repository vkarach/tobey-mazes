package sk.tuke.gamestudio.server.webservice;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import sk.tuke.gamestudio.server.account.AccountException;
import sk.tuke.gamestudio.server.account.AccountService;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@Profile("server")
public class AuthRest {

    private final AccountService accountService;

    public AuthRest(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping("/login")
    public String login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        return accountService.login(body.get("username"), body.get("password"), request.getRemoteAddr()).token();
    }

    @PostMapping("/send-email-code")
    public void sendEmailCode(@RequestBody Map<String, String> body, HttpServletRequest request) {
        accountService.sendRegistrationCode(body.get("email"), request.getRemoteAddr());
    }

    @PostMapping("/register")
    public String register(@RequestBody Map<String, String> body, HttpServletRequest request) {
        return accountService.register(
                body.get("username"), body.get("password"), body.get("email"), body.get("code"),
                request.getRemoteAddr()
        ).token();
    }

    @PostMapping("/send-password-change-code")
    public void sendPasswordChangeCode(Authentication auth, HttpServletRequest request) {
        accountService.sendPasswordChangeCode((Integer) auth.getPrincipal(), request.getRemoteAddr());
    }

    @PostMapping("/change-password-with-code")
    public String changePasswordWithCode(Authentication auth, @RequestBody Map<String, String> body) {
        return accountService.changePassword(
                (Integer) auth.getPrincipal(), body.get("code"), body.get("newPassword")
        );
    }

    @ExceptionHandler(AccountException.class)
    public ResponseEntity<Void> handle(AccountException e) {
        return ResponseEntity.status(e.getStatus()).build();
    }
}
