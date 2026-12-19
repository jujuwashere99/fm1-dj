/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

public final class DesktopSenderTest {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("klepto-tls-test-");
        Path keyfile = directory.resolve("keys.p12");
        Path bundle = directory.resolve("bundle.kldj");
        char[] password = "test-password".toCharArray();
        try {
            String executable = Path.of(System.getProperty("java.home"), "bin", "keytool.exe").toString();
            Process keytool = new ProcessBuilder(executable, "-genkeypair", "-alias", "test",
                    "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=Klepto test",
                    "-validity", "1", "-storetype", "PKCS12", "-keystore", keyfile.toString(),
                    "-storepass", new String(password), "-keypass", new String(password), "-noprompt")
                    .redirectErrorStream(true).start();
            byte[] keytoolOutput = keytool.getInputStream().readAllBytes();
            if (keytool.waitFor() != 0)
                throw new AssertionError("Could not create test certificate: " + new String(keytoolOutput));
            KeyStore keys = KeyStore.getInstance("PKCS12");
            try (InputStream input = Files.newInputStream(keyfile)) {
                keys.load(input, password);
            }
            String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(keys.getCertificate("test").getEncoded()));
            KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            managers.init(keys, password);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(managers.getKeyManagers(), null, null);
            byte[] payload = new byte[] {1, 2, 3, 4};
            Files.write(bundle, payload);
            String token = "0123456789abcdef0123456789abcdef";
            try (SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory()
                    .createServerSocket(0, 3, InetAddress.getByName("127.0.0.1"))) {
                server.setEnabledProtocols(new String[] {"TLSv1.2"});
                server.setSoTimeout(15000);
                AtomicReference<Throwable> serverFailure = new AtomicReference<>();
                Thread thread = new Thread(() -> {
                    try {
                        try (SSLSocket socket = (SSLSocket) server.accept();
                             DataInputStream input = new DataInputStream(socket.getInputStream());
                             DataOutputStream output = new DataOutputStream(socket.getOutputStream())) {
                            if (!"KLDJ1".equals(input.readUTF()) || !token.equals(input.readUTF())
                                    || !"Test folder".equals(input.readUTF()) || input.readLong() != payload.length)
                                throw new AssertionError("Unexpected transfer header.");
                            output.writeUTF("READY");
                            output.flush();
                            if (!Arrays.equals(payload, input.readNBytes(payload.length)))
                                throw new AssertionError("Unexpected transfer bytes.");
                            output.writeUTF("OK: test.wav");
                            output.flush();
                        }
                        try (SSLSocket socket = (SSLSocket) server.accept()) {
                            try {
                                socket.startHandshake();
                                throw new AssertionError("Incorrect certificate pin was accepted.");
                            } catch (java.io.IOException expected) { }
                        }
                        try (SSLSocket socket = (SSLSocket) server.accept();
                             DataInputStream input = new DataInputStream(socket.getInputStream());
                             DataOutputStream output = new DataOutputStream(socket.getOutputStream())) {
                            input.readUTF();
                            if (token.equals(input.readUTF()))
                                throw new AssertionError("Wrong-token test used the correct token.");
                            output.writeUTF("Authentication failed.");
                            output.flush();
                        }
                    } catch (Throwable exception) {
                        serverFailure.set(exception);
                    }
                });
                thread.start();
                String prefix = "127.0.0.1|" + server.getLocalPort() + "|";
                String result = DesktopSender.send(prefix + fingerprint + "|" + token, "Test folder", bundle);
                if (!"test.wav".equals(result))
                    throw new AssertionError("Incorrect success response.");
                try {
                    DesktopSender.send(prefix + "0".repeat(64) + "|" + token, "Test folder", bundle);
                    throw new AssertionError("Mismatched certificate was accepted.");
                } catch (javax.net.ssl.SSLException expected) { }
                try {
                    DesktopSender.send(prefix + fingerprint + "|" + "0".repeat(32), "Test folder", bundle);
                    throw new AssertionError("Incorrect token was accepted.");
                } catch (java.io.IOException expected) {
                    if (!"Authentication failed.".equals(expected.getMessage()))
                        throw expected;
                }
                thread.join(15000);
                if (thread.isAlive() || serverFailure.get() != null)
                    throw new AssertionError("Test server failed.", serverFailure.get());
            }
            System.out.println("TLS pinning, authentication and transfer passed.");
        } finally {
            Files.deleteIfExists(bundle);
            Files.deleteIfExists(keyfile);
            Files.deleteIfExists(directory);
        }
    }
}
