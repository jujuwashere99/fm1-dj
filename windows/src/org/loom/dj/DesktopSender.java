/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

final class DesktopSender {
    private DesktopSender() { }

    static String send(String code, String folder, Path bundle) throws IOException, GeneralSecurityException {
        PreparedBundle.safeFolderPath(folder);
        String[] parts = code.trim().split("\\|", -1);
        if (parts.length != 4 || !parts[0].matches("[0-9.]+")
                || !parts[2].matches("[0-9a-f]{64}") || !parts[3].matches("[0-9a-f]{32}"))
            throw new IOException("The phone pairing code is invalid.");
        int port;
        try {
            port = Integer.parseInt(parts[1]);
        } catch (NumberFormatException exception) {
            throw new IOException("The pairing code's port is invalid.", exception);
        }
        if (port < 1 || port > 65535)
            throw new IOException("The pairing code's port is invalid.");
        InetAddress address = InetAddress.getByName(parts[0]);
        if (!(address instanceof java.net.Inet4Address))
            throw new IOException("The pairing code's address is invalid.");
        byte[] expected = HexFormat.of().parseHex(parts[2]);
        TrustManager[] trust = {new X509TrustManager() {
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                throw new CertificateException("Client certificates are not accepted.");
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                if (chain == null || chain.length == 0)
                    throw new CertificateException("The phone did not provide its certificate.");
                try {
                    byte[] actual = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                    if (!MessageDigest.isEqual(expected, actual))
                        throw new CertificateException("The phone certificate does not match the pairing code.");
                } catch (GeneralSecurityException exception) {
                    throw new CertificateException("Could not verify the phone certificate.", exception);
                }
            }
        }};
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, trust, null);
        long length = Files.size(bundle);
        if (length <= 0 || length > 2L * 1024 * 1024 * 1024)
            throw new IOException("Prepared track size is invalid.");
        try (Socket plain = new Socket()) {
            plain.connect(new InetSocketAddress(address, port), 10000);
            plain.setSoTimeout(60000);
            try (SSLSocket socket = (SSLSocket) ssl.getSocketFactory().createSocket(
                    plain, parts[0], port, true)) {
                socket.setEnabledProtocols(new String[] {"TLSv1.2"});
                socket.startHandshake();
                try (DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                     DataInputStream input = new DataInputStream(socket.getInputStream())) {
                    output.writeUTF("KLDJ1");
                    output.writeUTF(parts[3]);
                    output.writeUTF(folder);
                    output.writeLong(length);
                    output.flush();
                    String ready = input.readUTF();
                    if (!"READY".equals(ready))
                        throw new IOException(ready);
                    try (InputStream source = Files.newInputStream(bundle)) {
                        byte[] buffer = new byte[65536];
                        long remaining = length;
                        while (remaining > 0) {
                            int count = source.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                            if (count < 0)
                                throw new IOException("Prepared track changed during transfer.");
                            output.write(buffer, 0, count);
                            remaining -= count;
                        }
                        if (source.read() != -1)
                            throw new IOException("Prepared track changed during transfer.");
                    }
                    output.flush();
                    String result = input.readUTF();
                    if (!result.startsWith("OK: "))
                        throw new IOException(result);
                    return result.substring(4);
                }
            }
        }
    }
}
