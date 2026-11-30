package com.pintland.dashboard;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Password-free login. A GM runs /dashboard in game and gets a link carrying a random
 * one-time token. Opening it swaps the token for a session cookie. Tokens are 256-bit,
 * single use and expire in minutes; sessions expire in hours. Failed or repeated login
 * attempts are rate-limited per IP so tokens can't be guessed.
 */
final class TokenAuth {

    record Session(String player, long expires) {
    }

    private record Token(String player, long expires) {
    }

    static final int MAX_ATTEMPTS_PER_WINDOW = 20;
    static final long ATTEMPT_WINDOW_MS = 10 * 60_000L;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> attempts = new ConcurrentHashMap<>();
    private final long tokenTtl;
    private final long sessionTtl;
    private final LongSupplier clock;

    TokenAuth(long tokenTtlMillis, long sessionTtlMillis, LongSupplier clock) {
        this.tokenTtl = tokenTtlMillis;
        this.sessionTtl = sessionTtlMillis;
        this.clock = clock;
    }

    /** A fresh one-time login token for this player (any older unused token of theirs stays valid until it expires). */
    String issue(String player) {
        purge();
        String t = randomId();
        tokens.put(t, new Token(player, clock.getAsLong() + tokenTtl));
        return t;
    }

    /**
     * Redeems a token for a new session id. Empty if the token is unknown, used or expired,
     * or if this IP has made too many attempts.
     */
    Optional<String> redeem(String token, String ip) {
        long now = clock.getAsLong();
        Deque<Long> q = attempts.computeIfAbsent(ip, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() > ATTEMPT_WINDOW_MS) {
                q.pollFirst();
            }
            if (q.size() >= MAX_ATTEMPTS_PER_WINDOW) {
                return Optional.empty();
            }
            q.addLast(now);
        }
        Token t = token == null ? null : tokens.remove(token);
        if (t == null || t.expires() < now) {
            return Optional.empty();
        }
        String sid = randomId();
        sessions.put(sid, new Session(t.player(), now + sessionTtl));
        return Optional.of(sid);
    }

    Optional<Session> session(String sid) {
        if (sid == null) {
            return Optional.empty();
        }
        Session s = sessions.get(sid);
        if (s == null) {
            return Optional.empty();
        }
        if (s.expires() < clock.getAsLong()) {
            sessions.remove(sid);
            return Optional.empty();
        }
        return Optional.of(s);
    }

    void revoke(String sid) {
        if (sid != null) {
            sessions.remove(sid);
        }
    }

    long sessionTtlMillis() {
        return sessionTtl;
    }

    private void purge() {
        long now = clock.getAsLong();
        tokens.values().removeIf(t -> t.expires() < now);
        sessions.values().removeIf(s -> s.expires() < now);
    }

    private String randomId() {
        byte[] b = new byte[32];
        random.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
