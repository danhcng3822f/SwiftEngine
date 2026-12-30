package top.niunaijun.blackbox.fake.service.libcore;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Resolves names through AdGuard DNS over DNS-over-TLS, so blocked ad and tracker domains come
 * back as {@code 0.0.0.0} and the connection to them fails.
 *
 * <p>This is driven from the {@code android_getaddrinfo} hook in {@link OsStub}, which is the one
 * funnel every Java-level lookup in a sandboxed process goes through. Nothing here touches VPN,
 * routing, or any system state: a failure at any point returns null and the caller falls back to
 * the platform resolver, so the worst case is that ad blocking does not happen — never that
 * networking breaks.
 *
 * <p>Resolution performed by native code (a C or C++ library calling {@code getaddrinfo} itself)
 * never reaches this class and is therefore not blocked.
 */
final class AdBlockDns {

    private static final String TAG = "AdBlockDns";

    private static final String UPSTREAM_HOSTNAME = "dns.adguard.com";
    /** AdGuard's anycast address as raw bytes, so connecting never triggers a name lookup. */
    private static final byte[] UPSTREAM_ADDRESS = {94, (byte) 140, 14, 14};
    private static final int UPSTREAM_PORT = 853;

    private static final int TYPE_A = 1;
    private static final int TYPE_AAAA = 28;
    private static final int CLASS_IN = 1;

    private static final int HEADER_BYTES = 12;
    private static final int MAX_CACHE_ENTRIES = 256;
    private static final long MIN_TTL_SECONDS = 30;
    private static final long MAX_TTL_SECONDS = 600;

    private static final Object LOCK = new Object();
    private static final Random RANDOM = new Random();

    /** Hostname to its answers, most recently used last. */
    private static final Map<String, CacheEntry> CACHE =
            new LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            };

    private static DnsOverTls sUpstream;

    /**
     * Set while this class is doing its own work, so anything it resolves internally goes to the
     * system resolver instead of coming back through the hook that called us.
     */
    private static final ThreadLocal<Boolean> RESOLVING = new ThreadLocal<>();

    private AdBlockDns() {
    }

    static boolean isEnabled() {
        try {
            return BlackBoxCore.get().isAdBlockEnabled();
        } catch (Throwable t) {
            // A configuration that is not available yet must never turn a lookup into a failure.
            return false;
        }
    }

    /**
     * @param hints the caller's address family preference, as passed to
     *     {@code android_getaddrinfo}; null means no preference
     * @return the resolved addresses, or null to tell the caller to use the system resolver
     */
    static InetAddress[] resolve(String host, InetAddress hints) {
        if (host == null || host.isEmpty()) {
            return null;
        }
        // Re-entrancy guard: a lookup made from inside our own resolution must not be answered
        // here, or the two recurse until the stack overflows.
        if (Boolean.TRUE.equals(RESOLVING.get())) {
            return null;
        }
        RESOLVING.set(Boolean.TRUE);
        try {
            // The hints argument carries the family the caller asked for. Ignoring it and always
            // answering with A records would hand IPv4 addresses to a caller that asked for IPv6
            // only, which is a wrong answer rather than a missing one.
            if (hints instanceof Inet6Address) {
                return query(host, TYPE_AAAA);
            }
            if (hints instanceof Inet4Address) {
                return query(host, TYPE_A);
            }
            // No preference: IPv4 is what almost every caller can use, so try it first and only
            // spend a second query when the name has no A record at all.
            InetAddress[] ipv4 = query(host, TYPE_A);
            return ipv4 != null ? ipv4 : query(host, TYPE_AAAA);
        } finally {
            RESOLVING.remove();
        }
    }

    private static InetAddress[] query(String host, int type) {
        String key = host.toLowerCase(Locale.US) + '#' + type;
        CacheEntry cached = get(key);
        if (cached != null) {
            return cached.toAddresses(host);
        }

        try {
            byte[] response = upstream().query(buildQuery(host, type));
            if (response == null) {
                return null;
            }
            Answer answer = parse(response, type);
            if (answer == null || answer.addresses.isEmpty()) {
                return null;
            }
            put(key, answer);
            // Log the addresses, not just the count: a blocked domain is recognisable by the
            // 0.0.0.0 AdGuard hands back, and that is what makes the feature verifiable from
            // logcat rather than by trusting it.
            Slog.d(TAG, (isBlocked(answer.addresses) ? "BLOCKED " : "resolved ") + host
                    + " " + typeName(type) + " -> " + describe(answer.addresses)
                    + " (ttl " + answer.ttlSeconds + "s)");
            return answer.toAddresses(host);
        } catch (Throwable t) {
            // Fall back rather than fail: an app that cannot resolve is worse than an unblocked ad.
            Slog.w(TAG, "resolve(" + host + ", " + typeName(type)
                    + ") failed, using the system resolver: " + t);
            return null;
        }
    }

    private static String typeName(int type) {
        return type == TYPE_AAAA ? "AAAA" : "A";
    }

    private static DnsOverTls upstream() {
        synchronized (LOCK) {
            if (sUpstream == null) {
                sUpstream = new DnsOverTls(UPSTREAM_HOSTNAME, UPSTREAM_ADDRESS, UPSTREAM_PORT);
            }
            return sUpstream;
        }
    }

    private static CacheEntry get(String key) {
        synchronized (LOCK) {
            CacheEntry entry = CACHE.get(key);
            if (entry == null) {
                return null;
            }
            if (entry.expiresAtMillis < System.currentTimeMillis()) {
                CACHE.remove(key);
                return null;
            }
            return entry;
        }
    }

    private static void put(String key, Answer answer) {
        synchronized (LOCK) {
            CACHE.put(key, new CacheEntry(answer.addresses, System.currentTimeMillis()
                    + answer.ttlSeconds * 1000L));
        }
    }

    private static byte[] buildQuery(String host, int type) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
        DataOutputStream out = new DataOutputStream(bytes);

        out.writeShort(RANDOM.nextInt(0xFFFF));
        out.writeShort(0x0100);     // standard query, recursion desired
        out.writeShort(1);          // one question
        out.writeShort(0);          // no answers
        out.writeShort(0);          // no authority records
        out.writeShort(0);          // no additional records

        for (String label : host.split("\\.")) {
            byte[] raw = label.getBytes("US-ASCII");
            if (raw.length == 0 || raw.length > 63) {
                return null;
            }
            out.writeByte(raw.length);
            out.write(raw);
        }
        out.writeByte(0);           // root label
        out.writeShort(type);
        out.writeShort(CLASS_IN);
        out.flush();
        return bytes.toByteArray();
    }

    /**
     * Walks the answer section and collects A records.
     *
     * @return null when the response is malformed or carries a non-zero rcode
     */
    private static Answer parse(byte[] data, int expectedType) {
        if (data.length < HEADER_BYTES) {
            return null;
        }
        int expectedLength = expectedType == TYPE_AAAA ? 16 : 4;
        int rcode = data[3] & 0x0F;
        if (rcode != 0) {
            Slog.d(TAG, "upstream returned rcode " + rcode);
            return null;
        }
        int questions = readShort(data, 4);
        int answers = readShort(data, 6);

        int offset = HEADER_BYTES;
        for (int i = 0; i < questions; i++) {
            offset = skipName(data, offset) + 4;
            if (offset >= data.length) {
                return null;
            }
        }

        List<byte[]> addresses = new ArrayList<>();
        long ttl = MAX_TTL_SECONDS;
        for (int i = 0; i < answers; i++) {
            offset = skipName(data, offset);
            if (offset + 10 > data.length) {
                break;
            }
            int type = readShort(data, offset);
            long recordTtl = readInt(data, offset + 4);
            int length = readShort(data, offset + 8);
            int rdata = offset + 10;
            if (rdata + length > data.length) {
                break;
            }
            if (type == expectedType && length == expectedLength) {
                byte[] address = new byte[expectedLength];
                System.arraycopy(data, rdata, address, 0, expectedLength);
                addresses.add(address);
                ttl = Math.min(ttl, recordTtl);
            }
            offset = rdata + length;
        }

        if (addresses.isEmpty()) {
            return null;
        }
        long clamped = Math.max(MIN_TTL_SECONDS, Math.min(MAX_TTL_SECONDS, ttl));
        return new Answer(addresses, clamped);
    }

    /** Advances past a name, following the compression pointer form when present. */
    private static int skipName(byte[] data, int offset) {
        while (offset < data.length) {
            int length = data[offset] & 0xFF;
            if (length == 0) {
                return offset + 1;
            }
            if ((length & 0xC0) == 0xC0) {
                return offset + 2;
            }
            offset += 1 + length;
        }
        return offset;
    }

    private static int readShort(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
    }

    private static long readInt(byte[] data, int offset) {
        return ((long) (data[offset] & 0xFF) << 24)
                | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8)
                | (data[offset + 3] & 0xFF);
    }

    /** AdGuard answers a blocked domain with 0.0.0.0 (or ::), which is how a block is spotted. */
    private static boolean isBlocked(List<byte[]> addresses) {
        for (byte[] address : addresses) {
            boolean zero = true;
            for (byte b : address) {
                if (b != 0) {
                    zero = false;
                    break;
                }
            }
            if (zero) {
                return true;
            }
        }
        return false;
    }

    private static String describe(List<byte[]> addresses) {
        StringBuilder text = new StringBuilder();
        for (byte[] address : addresses) {
            if (text.length() > 0) {
                text.append(", ");
            }
            try {
                text.append(InetAddress.getByAddress(address).getHostAddress());
            } catch (UnknownHostException ignored) {
                text.append('?');
            }
        }
        return text.toString();
    }

    private static InetAddress[] toInetAddresses(List<byte[]> addresses, String host) {
        List<InetAddress> result = new ArrayList<>(addresses.size());
        for (byte[] address : addresses) {
            try {
                result.add(InetAddress.getByAddress(host, address));
            } catch (UnknownHostException ignored) {
                // getByAddress only rejects a wrong length, which we have already checked.
            }
        }
        return result.toArray(new InetAddress[0]);
    }

    private static final class Answer {
        final List<byte[]> addresses;
        final long ttlSeconds;

        Answer(List<byte[]> addresses, long ttlSeconds) {
            this.addresses = addresses;
            this.ttlSeconds = ttlSeconds;
        }

        InetAddress[] toAddresses(String host) {
            return toInetAddresses(addresses, host);
        }
    }

    private static final class CacheEntry {
        final List<byte[]> addresses;
        final long expiresAtMillis;

        CacheEntry(List<byte[]> addresses, long expiresAtMillis) {
            this.addresses = addresses;
            this.expiresAtMillis = expiresAtMillis;
        }

        InetAddress[] toAddresses(String host) {
            return toInetAddresses(addresses, host);
        }
    }
}
