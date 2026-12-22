package sk.tuke.gamestudio.server.account;

import sk.tuke.gamestudio.entity.User;

public record AccountSession(User user, String token) {}
