package com.c1ylco.mycnotes.pqtprobe;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.Provider;
import java.security.Security;
import java.util.Arrays;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.bouncycastle.tls.TlsException;

/** Separate, test-only APK. Never installed as MycNotes. */
public final class ProbeInstrumentation extends Instrumentation {
    private Bundle options;

    @Override
    public void onCreate(Bundle args) {
        options = args;
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            if (Build.VERSION.SDK_INT != 34) throw new AssertionError("This probe requires Android 14");
            String[] before = providerNames();
            String hostname = options.getString("hostname");
            int port = Integer.parseInt(options.getString("port"));
            boolean expected = Boolean.parseBoolean(options.getString("permit"));
            TrustManagerFactory trust = BcHybridHandshake.platformTrust();
            boolean authenticated = false;
            try (Socket raw = new Socket()) {
                raw.connect(new InetSocketAddress("127.0.0.1", port), 3000);
                raw.setSoTimeout(3000);
                try (SSLSocket verified = BcHybridHandshake.authenticate(raw, hostname, port, trust)) {
                    authenticated = true;
                    if (!expected) throw new AssertionError("Rejected fixture unexpectedly authenticated");
                    verified.getOutputStream().write(
                        "Authorization: TEST ONLY\r\n".getBytes(StandardCharsets.US_ASCII));
                    verified.getOutputStream().flush();
                } catch (SSLException | TlsException rejected) {
                    if (authenticated || !raw.isClosed()) throw rejected;
                }
            }
            if (authenticated != expected) throw new AssertionError("Unexpected policy result");
            if (!Arrays.equals(before, providerNames()))
                throw new AssertionError("Global crypto providers changed");
            result.putString("stream", "\nMYCNOTES_PQT_PROBE_OK\n");
            result.putString("trust_provider", trust.getProvider().getName());
            finish(Activity.RESULT_OK, result);
        } catch (Exception | AssertionError error) {
            result.putString("stream", "\nMYCNOTES_PQT_PROBE_FAILED: " + error + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static String[] providerNames() {
        Provider[] providers = Security.getProviders();
        String[] names = new String[providers.length];
        for (int i = 0; i < providers.length; i++) names[i] = providers[i].getName();
        return names;
    }
}
