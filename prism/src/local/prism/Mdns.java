package local.prism;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

/**
 * Answers mDNS for prism.local, so the web admin opens at http://prism.local:2324. Android's own NsdManager can only
 * advertise services, not choose the host name. IPv4 only; shares port 5353 with the system's mdnsd.
 * ponytail: no probing for a name conflict (RFC 6762 section 8); add it if there is ever a second Prism on the network.
 */
final class Mdns {
    static final String HOST = "prism.local";
    private static final int A = 1, NSEC = 47, ANY = 255, PORT = 5353;

    /** Runs for ever; rejoins when Wi-Fi drops, returns or changes address. */
    static void run() {
        while (true) {
            try { serve(); } catch (Exception ignored) { }   // no network yet, or it went away
            try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
        }
    }

    private static void serve() throws Exception {
        NetworkInterface ni = lan();
        if (ni == null) return;
        byte[] ip = ip(ni);
        InetAddress group = InetAddress.getByName("224.0.0.251");
        try (MulticastSocket s = new MulticastSocket(PORT)) {   // sets SO_REUSEADDR
            s.setNetworkInterface(ni);
            s.setTimeToLive(255);
            s.joinGroup(new InetSocketAddress(group, PORT), ni);
            s.setSoTimeout(15000);
            byte[] hello = reply(0, null, A, ip, false);
            s.send(new DatagramPacket(hello, hello.length, group, PORT));
            byte[] buf = new byte[9000];
            long checked = System.nanoTime();
            while (true) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                boolean got = true;
                try { s.receive(p); } catch (SocketTimeoutException e) { got = false; }
                if (System.nanoTime() - checked > 15_000_000_000L) {
                    checked = System.nanoTime();
                    NetworkInterface now = lan();
                    if (now == null || now.getIndex() != ni.getIndex() || !Arrays.equals(ip, ip(now))) return;
                }
                if (!got) continue;
                boolean legacy = p.getPort() != PORT;   // a plain DNS client: answer it directly
                byte[] out = answer(Arrays.copyOf(buf, p.getLength()), ip, legacy);
                if (out != null) s.send(new DatagramPacket(out, out.length, legacy ? p.getAddress() : group, legacy ? p.getPort() : PORT));
            }
        }
    }

    /** The Wi-Fi or Ethernet interface, not Tailscale's tunnel. */
    private static NetworkInterface lan() throws Exception {
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
            if (ni.isUp() && !ni.isLoopback() && !ni.isPointToPoint() && ni.supportsMulticast() && ip(ni) != null) return ni;
        return null;
    }

    private static byte[] ip(NetworkInterface ni) {
        for (InterfaceAddress a : ni.getInterfaceAddresses())
            if (a.getAddress() instanceof Inet4Address) return a.getAddress().getAddress();
        return null;
    }

    /** The reply to a query packet, or null when it isn't a question about HOST (or is malformed). */
    static byte[] answer(byte[] q, byte[] ip, boolean legacy) {
        try {
            if ((q[2] & 0xF8) != 0) return null;   // a response, or not a standard query
            int pos = 12;
            for (int n = u16(q, 4); n > 0; n--) {
                StringBuilder name = new StringBuilder();
                pos = name(q, pos, name);
                int type = u16(q, pos), cls = u16(q, pos + 2) & 0x7FFF;
                pos += 4;
                if (name.toString().equalsIgnoreCase(HOST) && (cls == 1 || cls == ANY))
                    return reply(u16(q, 0), legacy ? new int[]{type} : null, type, ip, legacy);
            }
        } catch (IndexOutOfBoundsException ignored) { }
        return null;
    }

    /** A record for A/ANY; for anything else (AAAA) an NSEC saying "only A exists", so clients don't wait for a timeout. */
    private static byte[] reply(int id, int[] question, int type, byte[] ip, boolean legacy) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int v : new int[]{legacy ? id : 0, 0x8400, question == null ? 0 : 1, 1, 0, 0}) w16(o, v);
        if (question != null) { host(o); w16(o, question[0]); w16(o, 1); }
        boolean a = type == A || type == ANY;
        host(o); w16(o, a ? A : NSEC); w16(o, legacy ? 1 : 0x8001);   // 0x8000 = replace what you have cached
        w16(o, 0); w16(o, legacy ? 10 : 120);
        if (a) { w16(o, 4); o.write(ip, 0, 4); }
        else { w16(o, HOST.length() + 2 + 3); host(o); o.write(0); o.write(1); o.write(0x40); }
        return o.toByteArray();
    }

    private static int u16(byte[] b, int i) { return (b[i] & 0xFF) << 8 | b[i + 1] & 0xFF; }
    private static void w16(ByteArrayOutputStream o, int v) { o.write(v >> 8); o.write(v); }

    private static void host(ByteArrayOutputStream o) {
        for (String l : HOST.split("\\.")) { byte[] b = l.getBytes(StandardCharsets.US_ASCII); o.write(b.length); o.write(b, 0, b.length); }
        o.write(0);
    }

    /** Reads a possibly compressed name; returns the position after it. */
    private static int name(byte[] b, int i, StringBuilder out) {
        int end = -1;
        for (int hops = 0; hops < 128; hops++) {
            int n = b[i] & 0xFF;
            if (n == 0) return end < 0 ? i + 1 : end;
            if (n >= 0xC0) { if (end < 0) end = i + 2; i = u16(b, i) & 0x3FFF; continue; }
            if (i + 1 + n > b.length) throw new IndexOutOfBoundsException();
            if (out.length() > 0) out.append('.');
            out.append(new String(b, i + 1, n, StandardCharsets.US_ASCII));
            i += n + 1;
        }
        throw new IndexOutOfBoundsException();   // pointer loop
    }

    /** Self-check (java -ea -cp build/cls local.prism.Mdns), or "serve" to run it by hand. */
    public static void main(String[] args) {
        if (args.length > 0) { run(); return; }
        byte[] ip = {(byte) 192, (byte) 168, 0, 43};
        byte[] q = {0, 7, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 1, 'x', 5, 'l', 'o', 'c', 'a', 'l', 0, 0, 1, 0, 1,
                5, 'P', 'r', 'i', 's', 'm', (byte) 0xC0, 14, 0, 1, (byte) 0x80, 1};   // x.local, then compressed Prism.local
        byte[] r = answer(q, ip, false);
        check(r != null && Arrays.equals(Arrays.copyOfRange(r, r.length - 4, r.length), ip) && u16(r, 0) == 0);
        check(u16(answer(q, ip, true), 0) == 7 && u16(answer(q, ip, true), 4) == 1);
        q[34] = 28;   // AAAA -> NSEC
        r = answer(q, ip, false);
        check(r[r.length - 1] == 0x40);
        q[26] = 'q'; check(answer(q, ip, false) == null);   // another name
        q[26] = 'P'; q[2] = (byte) 0x84; check(answer(q, ip, false) == null);   // a response
        q[2] = 0; for (int n = 0; n < q.length; n++) check(n > 36 || answer(Arrays.copyOf(q, n), ip, false) == null || n < 3);
        q[31] = (byte) 0xC0; q[32] = 31; check(answer(q, ip, false) == null);   // pointer loop
        System.out.println("mdns ok");
    }
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
}
