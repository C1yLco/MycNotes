package com.c1ylco.mycnotes.pqtprobe;

import java.net.Socket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.CertificateFactory;
import java.util.Arrays;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLException;
import org.bouncycastle.tls.TlsException;

public final class HostClient {
    public static void main(String[] args) throws Exception {
        String[] before = Arrays.stream(Security.getProviders()).map(p -> p.getName()).toArray(String[]::new);
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        KeyStore anchors = KeyStore.getInstance(KeyStore.getDefaultType());
        anchors.load(null, null);
        try (var input = Files.newInputStream(Path.of(args[0]))) {
            anchors.setCertificateEntry("fixture", CertificateFactory.getInstance("X.509").generateCertificate(input));
        }
        trust.init(anchors);
        int port = Integer.parseInt(args[2]);
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress("127.0.0.1", port), 3000);
        raw.setSoTimeout(3000);
        boolean allowed = false;
        try (SSLSocket verified = BcHybridHandshake.authenticate(raw, args[1], port, trust)) {
            allowed = true;
            verified.getOutputStream().write("Authorization: TEST ONLY\r\n".getBytes(StandardCharsets.US_ASCII));
            verified.getOutputStream().flush();
        } catch (SSLException | TlsException rejected) {
            if (allowed) throw rejected;
            if (!raw.isClosed()) throw new AssertionError("Failed socket still open");
            System.out.println("rejected: " + rejected);
        }
        if (allowed != Boolean.parseBoolean(args[3])) throw new AssertionError("Unexpected TLS result");
        String[] after = Arrays.stream(Security.getProviders()).map(p -> p.getName()).toArray(String[]::new);
        if (!Arrays.equals(before, after)) throw new AssertionError("Global providers changed");
    }
}
