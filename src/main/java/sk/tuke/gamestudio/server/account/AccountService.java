package sk.tuke.gamestudio.server.account;

import org.mindrot.jbcrypt.BCrypt;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import sk.tuke.gamestudio.entity.User;
import sk.tuke.gamestudio.service.EmailSendService;
import sk.tuke.gamestudio.service.EmailVerificationService;
import sk.tuke.gamestudio.service.SessionService;
import sk.tuke.gamestudio.service.UserService;
import sk.tuke.gamestudio.service.exception.EmailException;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
@Profile("server")
public class AccountService {
    static final int MAX_CODE_ATTEMPTS = 5;
    static final int MAX_SENDS_PER_EMAIL = 5;
    static final int MAX_SENDS_PER_IP = 10;
    static final int MAX_LOGINS_PER_IP_AND_NAME = 5;
    static final int MAX_LOGINS_PER_IP = 20;
    static final int MAX_LOGINS_PER_NAME = 100;
    static final int MAX_LOOKUPS_PER_IP = 60;

    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);
    private static final Duration SEND_WINDOW = Duration.ofHours(1);
    private static final Duration CODE_LIFETIME = Duration.ofMinutes(10);
    private static final Duration LOOKUP_WINDOW = Duration.ofMinutes(10);

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{3,60}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final int MAX_EMAIL_LENGTH = 60;
    private static final int MIN_PASSWORD_LENGTH = 3;
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final String DUMMY_HASH = BCrypt.hashpw("unused", BCrypt.gensalt());

    private final UserService userService;
    private final SessionService sessionService;
    private final EmailVerificationService emailVerificationService;
    private final EmailSendService emailSendService;
    private final RateLimiter limiter;
    private final SecureRandom random = new SecureRandom();

    public AccountService(UserService userService,
                          SessionService sessionService,
                          EmailVerificationService emailVerificationService,
                          EmailSendService emailSendService,
                          RateLimiter limiter) {
        this.userService = userService;
        this.sessionService = sessionService;
        this.emailVerificationService = emailVerificationService;
        this.emailSendService = emailSendService;
        this.limiter = limiter;
    }

    public AccountSession login(String name, String password, String ip) {
        if (name == null || password == null) throw wrongCredentials();

        String account = name.toLowerCase(Locale.ROOT);
        String pairKey = "login:" + ip + ":" + account;
        String ipKey = "login-ip:" + ip;
        String nameKey = "login-name:" + account;
        requireQuota(pairKey, MAX_LOGINS_PER_IP_AND_NAME, LOGIN_WINDOW);
        requireQuota(ipKey, MAX_LOGINS_PER_IP, LOGIN_WINDOW);
        requireQuota(nameKey, MAX_LOGINS_PER_NAME, LOGIN_WINDOW);

        Integer userId = userService.getUserIdByName(name);
        String hash = userId == null ? DUMMY_HASH : userService.getPasswordByUserId(userId);
        if (!passwordMatches(password, hash) || userId == null) throw wrongCredentials();

        limiter.reset(pairKey);
        limiter.release(ipKey);
        limiter.release(nameKey);
        return new AccountSession(new User(userId, name), currentOrNewToken(userId));
    }

    public void sendRegistrationCode(String email, String ip) {
        requireValidEmail(email);
        requireLookupQuota(ip);
        if (userService.emailExists(email)) throw emailTaken();
        sendCode(email, ip);
    }

    public void checkRegistration(String name, String password, String email, String ip) {
        requireValidName(name);
        requireValidPassword(password);
        requireValidEmail(email);
        requireLookupQuota(ip);
        requireFree(name, email);
    }

    public AccountSession register(String name, String password, String email, String code, String ip) {
        checkRegistration(name, password, email, ip);
        consumeCode(email, code);

        int userId;
        try {
            userId = userService.createUser(name, hash(password), email);
        } catch (DataIntegrityViolationException e) {
            throw new AccountException(HttpStatus.CONFLICT, "Name or email already taken");
        }
        return new AccountSession(new User(userId, name), sessionService.createSession(userId));
    }

    public void sendPasswordChangeCode(int userId, String ip) {
        sendCode(emailOf(userId), ip);
    }

    public String changePassword(int userId, String code, String newPassword) {
        requireValidPassword(newPassword);
        consumeCode(emailOf(userId), code);
        userService.changePassword(userId, hash(newPassword));
        sessionService.deleteSession(userId);
        return sessionService.createSession(userId);
    }

    public void logout(int userId) {
        sessionService.deleteSession(userId);
    }

    public void requireLookupQuota(String ip) {
        requireQuota("lookup:" + ip, MAX_LOOKUPS_PER_IP, LOOKUP_WINDOW);
    }

    private void sendCode(String email, String ip) {
        requireQuota("send-ip:" + ip, MAX_SENDS_PER_IP, SEND_WINDOW);
        requireQuota("send:" + email.toLowerCase(Locale.ROOT), MAX_SENDS_PER_EMAIL, SEND_WINDOW);

        int code = 100000 + random.nextInt(900000);
        emailVerificationService.expireEmail(email);
        emailVerificationService.saveEmailVerificationCode(email, code);
        limiter.reset(codeKey(email));
        try {
            emailSendService.sendCode(email, code);
        } catch (EmailException e) {
            emailVerificationService.expireEmail(email);
            throw new AccountException(HttpStatus.BAD_GATEWAY, "Could not send the email");
        }
    }

    private void consumeCode(String email, String code) {
        if (!limiter.tryAcquire(codeKey(email), MAX_CODE_ATTEMPTS, CODE_LIFETIME)) {
            emailVerificationService.expireEmail(email);
            throw new AccountException(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts, request a new code");
        }
        Integer stored = emailVerificationService.getCodeByEmail(email);
        if (stored == null || code == null || !stored.toString().equals(code.strip())) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "Wrong code");
        }
        emailVerificationService.expireEmail(email);
        limiter.reset(codeKey(email));
    }

    private String codeKey(String email) {
        return "code:" + email.toLowerCase(Locale.ROOT);
    }

    private String currentOrNewToken(int userId) {
        String token = sessionService.getSessionTokenByUserId(userId);
        if (token == null || sessionService.sessionTokenExpired(token)) {
            return sessionService.createSession(userId);
        }
        sessionService.updateSessionTokenExpireDate(token);
        return token;
    }

    private String emailOf(int userId) {
        String email = userService.getEmailByUserId(userId);
        if (email == null) throw new AccountException(HttpStatus.NOT_FOUND, "Account not found");
        return email;
    }

    private void requireFree(String name, String email) {
        if (userService.userExists(name)) {
            throw new AccountException(HttpStatus.CONFLICT, "Name already taken");
        }
        if (userService.emailExists(email)) throw emailTaken();
    }

    private void requireQuota(String key, int limit, Duration window) {
        if (!limiter.tryAcquire(key, limit, window)) {
            throw new AccountException(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts, try again later");
        }
    }

    private static void requireValidName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "Name: 3+ letters, digits, - or _");
        }
    }

    private static void requireValidPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "Password is too short");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "Password is too long");
        }
    }

    private static void requireValidEmail(String email) {
        if (email == null || email.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(email).matches()) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "Invalid email");
        }
    }

    private static boolean passwordMatches(String password, String hash) {
        try {
            return hash != null && BCrypt.checkpw(password, hash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String hash(String password) {
        return BCrypt.hashpw(password, BCrypt.gensalt());
    }

    private static AccountException wrongCredentials() {
        return new AccountException(HttpStatus.UNAUTHORIZED, "Wrong name or password");
    }

    private static AccountException emailTaken() {
        return new AccountException(HttpStatus.CONFLICT, "Email already taken");
    }
}
