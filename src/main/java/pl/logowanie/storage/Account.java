package pl.logowanie.storage;

import java.util.UUID;

public record Account(String name, UUID uuid, String passwordHash, boolean premium, UUID premiumUuid) {
    public Account withPassword(String hash) {
        return new Account(name, uuid, hash, premium, premiumUuid);
    }

    public Account withPremium(UUID mojangUuid) {
        return new Account(name, uuid, passwordHash, mojangUuid != null, mojangUuid);
    }
}
