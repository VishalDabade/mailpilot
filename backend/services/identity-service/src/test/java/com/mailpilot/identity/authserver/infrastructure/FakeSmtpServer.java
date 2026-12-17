package com.mailpilot.identity.authserver.infrastructure;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A tiny SMTP server for tests: plain text, AUTH LOGIN and PLAIN, keeps every message it is given. */
final class FakeSmtpServer implements AutoCloseable {

    record Received(String from, List<String> to, String data) {}

    private final ServerSocket server;
    private final String user;
    private final String password;
    final List<Received> received = new CopyOnWriteArrayList<>();

    FakeSmtpServer(String user, String password) throws IOException {
        this.server = new ServerSocket(0);
        this.user = user;
        this.password = password;
        Thread t = new Thread(this::serve, "fake-smtp");
        t.setDaemon(true);
        t.start();
    }

    int port() {
        return server.getLocalPort();
    }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket s = server.accept()) {
                talk(s);
            } catch (IOException e) {
                // closed, or the client hung up
            }
        }
    }

    private void talk(Socket s) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        OutputStream out = s.getOutputStream();
        say(out, "220 fake ESMTP");
        String from = null;
        List<String> to = new CopyOnWriteArrayList<>();
        String line;
        while ((line = in.readLine()) != null) {
            String cmd = line.toUpperCase();
            if (cmd.startsWith("EHLO")) {
                say(out, "250-fake\r\n250-AUTH LOGIN PLAIN\r\n250 OK");
            } else if (cmd.startsWith("HELO")) {
                say(out, "250 fake");
            } else if (cmd.startsWith("AUTH LOGIN")) {
                say(out, "334 VXNlcm5hbWU6");
                String u = decode(in.readLine());
                say(out, "334 UGFzc3dvcmQ6");
                String p = decode(in.readLine());
                say(out, user.equals(u) && password.equals(p) ? "235 OK" : "535 Authentication failed");
            } else if (cmd.startsWith("AUTH PLAIN")) {
                String[] parts = decode(line.substring(10).trim()).split("\u0000");
                boolean ok = parts.length == 3 && user.equals(parts[1]) && password.equals(parts[2]);
                say(out, ok ? "235 OK" : "535 Authentication failed");
            } else if (cmd.startsWith("MAIL FROM")) {
                from = line.substring(line.indexOf(':') + 1).trim();
                to.clear();
                say(out, "250 OK");
            } else if (cmd.startsWith("RCPT TO")) {
                String rcpt = line.substring(line.indexOf(':') + 1).trim();
                if (rcpt.contains("reject")) {
                    say(out, "550 No such user here");
                } else if (rcpt.contains("later")) {
                    say(out, "451 Mailbox busy, try again later");
                } else {
                    to.add(rcpt);
                    say(out, "250 OK");
                }
            } else if (cmd.startsWith("DATA")) {
                say(out, "354 End with .");
                StringBuilder data = new StringBuilder();
                String d;
                while ((d = in.readLine()) != null && !d.equals(".")) {
                    data.append(d).append('\n');
                }
                received.add(new Received(from, List.copyOf(to), data.toString()));
                say(out, "250 Queued");
            } else if (cmd.startsWith("QUIT")) {
                say(out, "221 Bye");
                return;
            } else {
                say(out, "250 OK");
            }
        }
    }

    private static String decode(String b64) {
        return new String(Base64.getDecoder().decode(b64 == null ? "" : b64.trim()), StandardCharsets.UTF_8);
    }

    private static void say(OutputStream out, String reply) throws IOException {
        out.write((reply + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
