/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Log;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Date;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.X509KeyManager;
import javax.security.auth.x500.X500Principal;

final class PhoneTransferServer implements AutoCloseable {
    interface Listener {
        void onTrack(String message);
        void onError(String message);
    }

    private static final String KEY_ALIAS = "klepto-transfer-ec-v3";
    private static final long MAX_BUNDLE_BYTES = 2L * 1024 * 1024 * 1024;
    private final Context context;
    private final Listener listener;
    private final SSLServerSocket server;
    private final byte[] token;
    private final String fingerprint;
    private final Thread worker;
    private volatile boolean stopped;
    private volatile SSLSocket client;

    PhoneTransferServer(Context context, InetAddress address, Listener listener) throws Exception {
        this.context = context.getApplicationContext();
        this.listener = listener;
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (!keys.containsAlias(KEY_ALIAS)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(256)
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                            KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(new X500Principal("CN=Klepto DJ"))
                    .setCertificateSerialNumber(BigInteger.ONE)
                    .setCertificateNotBefore(new Date(System.currentTimeMillis() - 86400000L))
                    .setCertificateNotAfter(new Date(System.currentTimeMillis() + 315360000000L))
                    .build());
            generator.generateKeyPair();
        }
        fingerprint = hex(MessageDigest.getInstance("SHA-256")
                .digest(keys.getCertificate(KEY_ALIAS).getEncoded()));
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, null);
        X509KeyManager delegate = null;
        for (KeyManager manager : managers.getKeyManagers())
            if (manager instanceof X509KeyManager) {
                delegate = (X509KeyManager) manager;
                break;
            }
        if (delegate == null)
            throw new java.security.GeneralSecurityException("No TLS key manager is available.");
        X509KeyManager keyManager = delegate;
        KeyManager[] selectedKey = {new X509KeyManager() {
            @Override public String[] getClientAliases(String keyType, Principal[] issuers) {
                return null;
            }
            @Override public String chooseClientAlias(String[] keyTypes, Principal[] issuers, Socket socket) {
                return null;
            }
            @Override public String[] getServerAliases(String keyType, Principal[] issuers) {
                return "EC".equals(keyType) ? new String[] {KEY_ALIAS} : null;
            }
            @Override public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
                return "EC".equals(keyType) ? KEY_ALIAS : null;
            }
            @Override public X509Certificate[] getCertificateChain(String alias) {
                return keyManager.getCertificateChain(alias);
            }
            @Override public PrivateKey getPrivateKey(String alias) {
                return keyManager.getPrivateKey(alias);
            }
        }};
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(selectedKey, null, new SecureRandom());
        server = (SSLServerSocket) ssl.getServerSocketFactory().createServerSocket(0, 4, address);
        server.setEnabledProtocols(new String[] {"TLSv1.2"});
        token = new byte[16];
        new SecureRandom().nextBytes(token);
        worker = new Thread(this::run, "klepto-wifi-transfer");
    }

    String pairingCode(InetAddress address) {
        return address.getHostAddress() + "|" + server.getLocalPort()
                + "|" + fingerprint + "|" + hex(token);
    }

    void start() {
        worker.start();
    }

    private void run() {
        while (!stopped) {
            try (SSLSocket socket = (SSLSocket) server.accept()) {
                client = socket;
                if (stopped)
                    break;
                socket.setSoTimeout(60000);
                handle(socket);
            } catch (SocketException exception) {
                if (!stopped) {
                    Log.w("LoomTransfer", "Transfer connection failed", exception);
                    listener.onError("Transfer connection failed: " + exception.getMessage());
                }
            } catch (IOException | RuntimeException exception) {
                if (!stopped) {
                    Log.w("LoomTransfer", "Transfer failed", exception);
                    listener.onError("Transfer failed: " + exception.getMessage());
                }
            } finally {
                client = null;
            }
        }
    }

    private void handle(SSLSocket socket) throws IOException {
        try (DataInputStream input = new DataInputStream(socket.getInputStream());
             DataOutputStream output = new DataOutputStream(socket.getOutputStream())) {
            if (!"KLDJ1".equals(input.readUTF()))
                throw new IOException("Unsupported transfer protocol.");
            String supplied = input.readUTF();
            if (!MessageDigest.isEqual(hex(token).getBytes(StandardCharsets.US_ASCII),
                    supplied.getBytes(StandardCharsets.US_ASCII))) {
                output.writeUTF("Authentication failed.");
                output.flush();
                return;
            }
            String folder = PreparedBundle.safeFolderPath(input.readUTF());
            long length = input.readLong();
            if (length <= 0 || length > MAX_BUNDLE_BYTES)
                throw new IOException("Transfer size is invalid.");
            File bundle = File.createTempFile("klepto-receive-", ".kldj", context.getCacheDir());
            try {
                output.writeUTF("READY");
                output.flush();
                try (FileOutputStream stream = new FileOutputStream(bundle)) {
                    byte[] buffer = new byte[65536];
                    long remaining = length;
                    while (remaining > 0) {
                        int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                        if (count < 0)
                            throw new IOException("Transfer ended before the file was complete.");
                        stream.write(buffer, 0, count);
                        remaining -= count;
                    }
                    stream.getFD().sync();
                }
                try {
                    String name = PreparedTrackStore.install(context, bundle, folder);
                    output.writeUTF("OK: " + name);
                    listener.onTrack(name + " added to " + folder + ".");
                } catch (IOException | RuntimeException exception) {
                    String detail = exception.getMessage();
                    output.writeUTF("ERROR: " + (detail == null ? "Import failed." : detail));
                    listener.onError("Import failed: " + detail);
                }
                output.flush();
            } finally {
                if (!bundle.delete() && bundle.exists())
                    listener.onError("Could not remove a temporary transfer file.");
            }
        }
    }

    private static String hex(byte[] bytes) {
        char[] chars = "0123456789abcdef".toCharArray();
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            result[i * 2] = chars[(bytes[i] & 255) >>> 4];
            result[i * 2 + 1] = chars[bytes[i] & 15];
        }
        return new String(result);
    }

    @Override
    public void close() throws IOException {
        stopped = true;
        IOException failure = null;
        try {
            server.close();
        } catch (IOException exception) {
            failure = exception;
        }
        SSLSocket connected = client;
        if (connected != null) {
            try {
                connected.close();
            } catch (IOException exception) {
                if (failure == null)
                    failure = exception;
                else
                    failure.addSuppressed(exception);
            }
        }
        if (failure != null)
            throw failure;
    }
}
