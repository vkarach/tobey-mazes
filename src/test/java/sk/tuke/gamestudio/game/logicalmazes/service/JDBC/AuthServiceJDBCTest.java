package sk.tuke.gamestudio.game.logicalmazes.service.JDBC;

import org.junit.jupiter.api.Test;
import sk.tuke.gamestudio.entity.User;
import sk.tuke.gamestudio.service.AuthService;
import sk.tuke.gamestudio.service.EmailVerificationService;
import sk.tuke.gamestudio.service.impl.JDBC.EmailVerificationServiceJDBC;
import sk.tuke.gamestudio.service.impl.JDBC.SessionServiceJDBC;
import sk.tuke.gamestudio.service.impl.JDBC.UserServiceJDBC;
import sk.tuke.gamestudio.service.SessionService;
import sk.tuke.gamestudio.service.UserService;
import sk.tuke.gamestudio.service.impl.*;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public class AuthServiceJDBCTest {
    private final AuthService authService;
    private final UserService userService;
    private final SessionService sessionService;
    private final EmailVerificationService emailVerificationService;

    public AuthServiceJDBCTest() {
        this.userService = new UserServiceJDBC();
        this.sessionService = new SessionServiceJDBC();
        this.emailVerificationService = new EmailVerificationServiceJDBC();
        this.authService = new AuthServiceImpl(userService, sessionService, null, emailVerificationService);
    }

    @Test
    public void registerTest() {
        String userName = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();

        User user = register(userName, password);

        assertTrue(userService.userExists(userName));

        Integer userId = userService.getUserIdByName(userName);

        assertEquals(user.getId(), userId);

        String name = userService.getUserNameById(userId);

        assertEquals(user.getName(), name);

        authService.deleteSession();
        userService.deleteUserByName(userName);
    }

    @Test
    public void loginTest() {
        String userName = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();

        User registeredUser = register(userName, password);

        assertTrue(userService.userExists(userName));

        User loggedInUser = authService.login(userName, password);

        assertEquals(registeredUser.getId(), loggedInUser.getId());
        assertEquals(registeredUser.getName(), loggedInUser.getName());

        User loggedInWithWrongPassword = authService.login(userName, "wrongPassword");

        assertNull(loggedInWithWrongPassword);

        authService.deleteSession();
        userService.deleteUserByName(userName);
    }

    @Test
    public void updateSessionTest() {
        String userName = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();

        int userId = userService.createUser(userName, password, UUID.randomUUID() + "@gmail.com");

        String sessionToken = sessionService.createSession(userId);

        authService.saveSession(sessionToken);

        User user = authService.getUserBySessionToken();

        assertNull(user);

        authService.updateSession(userId);

        user = authService.getUserBySessionToken();

        assertEquals(userId, user.getId());
        assertEquals(userName, user.getName());

        authService.deleteSession();
        userService.deleteUserByName(userName);
    }

    @Test
    public void getUserBySessionTokenTest() {
        String userName = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();

        int userId = userService.createUser(userName, password, UUID.randomUUID() + "@gmail.com");

        assertTrue(userService.userExists(userName));

        authService.updateSession(userId);

        User user = authService.getUserBySessionToken();

        assertEquals(user.getId(), userId);
        assertEquals(user.getName(), userName);

        authService.deleteSession();
        userService.deleteUserByName(userName);
    }

    @Test
    public void deleteSessionTest() {
        String userName = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();

        int userId = userService.createUser(userName, password, UUID.randomUUID() + "@gmail.com");

        assertTrue(userService.userExists(userName));

        authService.updateSession(userId);

        User user = authService.getUserBySessionToken();

        assertNotNull(user);

        authService.deleteSession();

        user = authService.getUserBySessionToken();

        assertNull(user);

        userService.deleteUserByName(userName);
    }

    @Test
    public void sessionWithExpiredDateTest() {
        String userName = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();

        int userId = userService.createUser(userName, password, UUID.randomUUID() + "@gmail.com");

        assertTrue(userService.userExists(userName));

        String sessionToken = sessionService.createSession(userId);

        authService.saveSession(sessionToken);

        User user = authService.getUserBySessionToken();

        assertNull(user);

        authService.updateSession(userId);

        User userFromSession = authService.getUserBySessionToken();

        assertEquals(userId, userFromSession.getId());
        assertEquals(userName, userFromSession.getName());

        authService.deleteSession();
        userService.deleteUserByName(userName);
    }

    @Test
    public void changePasswordRevokesTheOldSessionTest() {
        String userName = UUID.randomUUID().toString();
        String email = UUID.randomUUID() + "@gmail.com";
        int userId = userService.createUser(userName, "unused", email);
        authService.updateSession(userId);
        String oldToken = sessionService.getSessionTokenByUserId(userId);
        emailVerificationService.saveEmailVerificationCode(email, 123456);

        assertFalse(authService.changePasswordWithCode(userId, 654321, "newPassword"));
        assertTrue(authService.changePasswordWithCode(userId, 123456, "newPassword"));

        assertTrue(sessionService.sessionTokenExpired(oldToken));
        assertNotNull(authService.login(userName, "newPassword"));

        authService.deleteSession();
        assertNull(sessionService.getSessionTokenByUserId(userId));
        userService.deleteUserByName(userName);
    }

    private User register(String userName, String password) {
        String email = UUID.randomUUID() + "@gmail.com";
        emailVerificationService.saveEmailVerificationCode(email, 123456);
        return authService.registerWithCode(userName, password, email, 123456);
    }
}
