package us.dateplanner.auth;

import java.util.Optional;

public enum OAuthProvider {
    GOOGLE("google", "Google"),
    KAKAO("kakao", "Kakao"),
    NAVER("naver", "Naver");

    private final String id;
    private final String displayName;

    OAuthProvider(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    /** Lower-case provider key used in URLs, tokens and registration ids. */
    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static Optional<OAuthProvider> fromId(String id) {
        for (OAuthProvider p : values()) {
            if (p.id.equals(id)) return Optional.of(p);
        }
        return Optional.empty();
    }
}
