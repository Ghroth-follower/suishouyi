package app.suishouyi;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.RouteInfo;
import android.net.wifi.WifiManager;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.NetworkInterface;

/** Reaches the PC over Wi-Fi, also while mobile data or a VPN is the default way out. */
final class Lan implements Chatbox.Wire, Discovery.Binder {
    private final WifiManager.MulticastLock multicast;
    private final ConnectivityManager networks;
    private volatile Network wifi;
    private volatile String address = "";
    private volatile int port;

    Lan(Context context, Runnable changed) {
        multicast = context.getSystemService(WifiManager.class).createMulticastLock("find VRChat");
        networks = context.getSystemService(ConnectivityManager.class);
        NetworkRequest any = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build();
        networks.registerNetworkCallback(any, new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                wifi = network;
                changed.run();
            }

            @Override
            public void onLost(Network network) {
                if (network.equals(wifi)) wifi = null;
                changed.run();
            }
        });
    }

    /** An empty address is nowhere. */
    void aim(String address, int port) {
        this.address = address;
        this.port = port;
    }

    @Override
    public void bind(DatagramSocket socket, NetworkInterface on) {
        Network network = wifi;
        LinkProperties link = network == null ? null : networks.getLinkProperties(network);
        // A PC on this phone's own hotspot is not behind its Wi-Fi
        if (link != null && on.getName().equals(link.getInterfaceName())) bind(socket, network);
    }

    private static void bind(DatagramSocket socket, Network network) {
        try {
            network.bindSocket(socket);
        } catch (IOException forbidden) {
            // Some VPNs insist on carrying everything. Most still let the local network through
        }
    }

    @Override
    public void send(byte[] packet) throws IOException {
        if (address.isEmpty()) throw new IOException("no address");
        InetAddress pc = InetAddress.getByName(address);
        Network network = wifi;
        // Mobile data would take the packet and lose it without a word
        if (network == null && pc.isSiteLocalAddress() && Discovery.interfaces().isEmpty()) {
            throw new IOException("no local network");
        }
        try (DatagramSocket socket = new DatagramSocket()) {
            if (network != null && isBehind(network, pc)) bind(socket, network);
            socket.send(new DatagramPacket(packet, packet.length, pc, port));
        }
    }

    private boolean isBehind(Network network, InetAddress pc) {
        LinkProperties link = networks.getLinkProperties(network);
        if (link == null) return false;
        for (RouteInfo route : link.getRoutes()) {
            if (!route.isDefaultRoute() && route.matches(pc)) return true;
        }
        return false;
    }

    void search(long millis, Discovery.Listener listener) throws InterruptedException {
        multicast.acquire();
        try {
            Discovery.search(Discovery.interfaces(), millis, this, listener);
        } finally {
            multicast.release();
        }
    }
}
