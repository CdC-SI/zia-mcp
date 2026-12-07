package zas.admin.zia.mcp.documents;

import zas.admin.zia.mcp.transport.RequestCredentials;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Documents ouverts, par utilisateur (empreinte du jeton Blue) et document : un document n'est jamais servi depuis le
 * cache à un autre jeton, qui repasse par la façade et ses droits. Durée de vie fixe, nombre d'entrées et taille
 * cumulée des PDF gardés bornés (les moins récemment utilisés sont évincés).
 */
final class DocumentCache {

    private record Entry(OpenDocument document, Instant expiresAt) {
    }

    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final int maxEntries;
    private final long maxBytes;
    private final Duration ttl;
    private final Clock clock;

    DocumentCache(int maxEntries, long maxBytes, Duration ttl, Clock clock) {
        this.maxEntries = maxEntries;
        this.maxBytes = maxBytes;
        this.ttl = ttl;
        this.clock = clock;
    }

    static String key(RequestCredentials credentials, String externalId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(credentials.bearer().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest) + '|' + externalId;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    synchronized OpenDocument get(String key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return null;
        }
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(key);
            return null;
        }
        return entry.document();
    }

    synchronized void put(String key, OpenDocument document) {
        entries.put(key, new Entry(document, clock.instant().plus(ttl)));
        evict();
    }

    synchronized void remove(String key) {
        entries.remove(key);
    }

    /** Applique les bornes (après l'ouverture d'un document ou l'ajout d'un PDF). */
    synchronized void evict() {
        Instant now = clock.instant();
        entries.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        long bytes = entries.values().stream().mapToLong(entry -> entry.document().retainedBytes()).sum();
        Iterator<Map.Entry<String, Entry>> eldest = entries.entrySet().iterator();
        while (eldest.hasNext() && entries.size() > 1 && (entries.size() > maxEntries || bytes > maxBytes)) {
            bytes -= eldest.next().getValue().document().retainedBytes();
            eldest.remove();
        }
    }

    synchronized int size() {
        return entries.size();
    }
}
