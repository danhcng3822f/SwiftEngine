package top.niunaijun.blackbox.fake.service.libcore;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.UnknownHostException;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import top.niunaijun.blackbox.utils.Slog;

/**
 * DNS-over-TLS client (RFC 7858): each message is framed by a two byte big-endian length prefix.
 *
 * <p>The connection is kept open and reused, because a TLS handshake per lookup would add
 * hundreds of milliseconds to every name an app resolves. A failed exchange drops the connection
 * and retries once, which covers the usual case of a server-side idle timeout.
 *
 * <p>This runs inside the sandboxed process and opens an ordinary outbound connection, so it needs
 * no VPN and changes no routing. If it cannot connect, the caller falls back to the system
 * resolver.
 */
class DnsOverTls {

    private static final String TAG = "DnsOverTls";

    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 4000;

    private final String hostname;
    private final InetAddress serverAddress;
    private final int port;
    private final Object lock = new Object();

    private SSLSocket socket;
    private DataInputStream in;
    private DataOutputStream out;

    /**
     * @param serverAddress the upstream's address, already parsed. It is deliberately taken as
     *     bytes rather than a host string: building an {@code InetSocketAddress} from a String
     *     resolves it, that lookup goes back through the hook that called us, and the two recurse
     *     until the stack overflows.
     */
    DnsOverTls(String hostname, byte[] serverAddress, int port) {
        this.hostname = hostname;
        this.serverAddress = parseAddress(serverAddress);
        this.port = port;
    }

    private static InetAddress parseAddress(byte[] raw) {
        try {
            return InetAddress.getByAddress(raw);
        } catch (UnknownHostException e) {
            // getByAddress only rejects a wrong length, and the address is a constant here.
            throw new IllegalArgumentException("bad upstream address length", e);
        }
    }

    /**
     * Sends one DNS query and returns the raw response.
     *
     * @return the response, or null when the upstream could not be reached
     */
    byte[] query(byte[] dnsQuery) {
        synchronized (lock) {
            try {
                return exchange(dnsQuery);
            } catch (IOException first) {
                Slog.w(TAG, "exchange with " + serverAddress + " failed (" + first.getMessage()
                        + "), reconnecting");
                closeQuietly();
                try {
                    return exchange(dnsQuery);
                } catch (IOException second) {
                    Slog.w(TAG, "retry with " + serverAddress + " failed: " + second.getMessage());
                    closeQuietly();
                    return null;
                }
            }
        }
    }

    private byte[] exchange(byte[] dnsQuery) throws IOException {
        ensureConnected();
        out.writeShort(dnsQuery.length);
        out.write(dnsQuery);
        out.flush();

        int length = in.readUnsignedShort();
        byte[] response = new byte[length];
        in.readFully(response);
        return response;
    }

    private void ensureConnected() throws IOException {
        if (socket != null && socket.isConnected() && !socket.isClosed()) {
            return;
        }
        closeQuietly();

        // Connect to the IP first and wrap afterwards: passing the hostname to createSocket() is
        // what puts it in the SNI extension and in certificate verification, and it works on every
        // API level we support (setServerNames() needs API 24).
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(serverAddress, port), CONNECT_TIMEOUT_MS);
            SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(plain, hostname, port, true);
            SSLParameters params = ssl.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            ssl.setSSLParameters(params);
            ssl.setSoTimeout(READ_TIMEOUT_MS);
            ssl.startHandshake();

            socket = ssl;
            in = new DataInputStream(ssl.getInputStream());
            out = new DataOutputStream(ssl.getOutputStream());
            Slog.d(TAG, "connected to " + hostname + " (" + serverAddress + ":" + port + ")");
        } catch (IOException e) {
            try {
                plain.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
    }

    private void closeQuietly() {
        in = null;
        out = null;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            socket = null;
        }
    }
}
