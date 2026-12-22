package sk.tuke.gamestudio.server.webservice;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import sk.tuke.gamestudio.server.account.AccountException;
import sk.tuke.gamestudio.server.account.AccountService;
import sk.tuke.gamestudio.service.UserService;

@RestController
@RequestMapping("/api/users")
public class UserServiceRest {
    private final UserService userService;
    private final AccountService accountService;

    public UserServiceRest(UserService userService, AccountService accountService) {
        this.userService = userService;
        this.accountService = accountService;
    }

    private void requireOwnership(Authentication auth, int targetUserId) {
        int tokenUserId = (Integer) auth.getPrincipal();
        if (tokenUserId != targetUserId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @GetMapping("/name/{name}/exists")
    public boolean userExists(@PathVariable("name") String userName, HttpServletRequest request) {
       accountService.requireLookupQuota(request.getRemoteAddr());
       return userService.userExists(userName);
    }

    @GetMapping("/email/{email}/exists")
    public boolean emailExists(@PathVariable String email, HttpServletRequest request) {
       accountService.requireLookupQuota(request.getRemoteAddr());
       return userService.emailExists(email);
    }

    @DeleteMapping("/{name}")
    void deleteUserByName(@PathVariable("name") String userName, Authentication auth) {
        Integer targetUserId = userService.getUserIdByName(userName);
        if (targetUserId == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        requireOwnership(auth, targetUserId);
        userService.deleteUserByName(userName);
    }

    @GetMapping("/{name}/id")
    Integer getUserIdByName(@PathVariable("name") String userName) {
        return userService.getUserIdByName(userName);
    }

    @GetMapping("/{userId}/name")
    String getUserNameById(@PathVariable int userId) {
        return userService.getUserNameById(userId);
    }

    @GetMapping("/{userId}/email")
    String getEmailByUserId(@PathVariable int userId, Authentication auth) {
        requireOwnership(auth, userId);
        return userService.getEmailByUserId(userId);
    }

    @ExceptionHandler(AccountException.class)
    ResponseEntity<Void> handle(AccountException e) {
        return ResponseEntity.status(e.getStatus()).build();
    }
}
