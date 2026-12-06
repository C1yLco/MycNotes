package com.c1ylco.mycnotes.pqtprobe;

/* Standalone proof, not currently included in the Android APK. */
import java.io.IOException;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jsse.BCSSLParameters;
import org.bouncycastle.jsse.BCSSLSocket;
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider;

public final class BcHybridHandshake {
    static final String GROUP = "X25519MLKEM768";
    private static final String TLS13 = "TLSv1.3";

    /**
     * Upgrades the already connected socket, and returns only after a fresh, authenticated hybrid
     * handshake. No global provider installation or modification of JSSE system properties.
     * In production, use the platform trust manager factory, not a test trust store.
     */
    static SSLSocket authenticate(Socket raw, String hostname, int port, TrustManagerFactory trust)
            throws IOException, GeneralSecurityException {
        SSLSocket socket = null;
        boolean authenticated = false;
        try {
            SSLContext tls = SSLContext.getInstance(TLS13, new BouncyCastleJsseProvider(
                new BouncyCastleProvider()));
            // Each connection has its own context/session store; there is no reusable ticket,
            // explicit saved session, external PSK, or source of application data before the gate.
            tls.init(null, trust.getTrustManagers(), null);
            socket = (SSLSocket) tls.getSocketFactory().createSocket(raw, hostname, port, true);
            if (!(socket instanceof BCSSLSocket)) throw new SSLHandshakeException("Unsupported provider");
            BCSSLSocket bc = (BCSSLSocket) socket;
            socket.setUseClientMode(true);
            BCSSLParameters parameters = bc.getParameters();
            parameters.setProtocols(new String[] {TLS13});
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            parameters.setNamedGroups(new String[] {GROUP});
            bc.setParameters(parameters);

            BCSSLParameters configured = bc.getParameters();
            if (!Arrays.equals(configured.getNamedGroups(), new String[] {GROUP})
                || !Arrays.equals(configured.getProtocols(), new String[] {TLS13})
                || !"HTTPS".equals(configured.getEndpointIdentificationAlgorithm())) {
                throw new SSLHandshakeException("Hybrid restriction was not applied");
            }
            socket.startHandshake();
            if (!TLS13.equals(socket.getSession().getProtocol())
                || socket.getSession().getPeerCertificates().length == 0) {
                throw new SSLHandshakeException("Hybrid peer was not authenticated");
            }
            authenticated = true;
            return socket;
        } finally {
            if (!authenticated) {
                try { if (socket != null) socket.close(); else raw.close(); }
                catch (IOException ignored) { /* Preserve the original failure. */ }
            }
        }
    }

    static TrustManagerFactory platformTrust() throws GeneralSecurityException {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        return factory;
    }

    private BcHybridHandshake() {}
}
