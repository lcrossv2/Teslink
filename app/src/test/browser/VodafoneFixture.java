import com.teslahub.app.LocalHttpServer;
import com.teslahub.app.LocalNetwork;
import java.io.UncheckedIOException;
import java.io.IOException;
import java.net.*;
import java.nio.file.*;
import java.util.List;
import kotlin.Unit;

/** Serves the real asset routes, session-cookie probe and CSP to the desktop browser. */
class VodafoneFixture {
    public static void main(String[] args) throws Exception {
        var binding = new LocalNetwork.Binding((Inet4Address) InetAddress.getByName("127.0.0.1"), 8, "loopback", false);
        var listener = new ServerSocket();
        var server = new LocalHttpServer(path -> {
            try { return Files.readAllBytes(Path.of(args[0], path)); }
            catch (IOException e) { throw new UncheckedIOException(e); }
        }, address -> Unit.INSTANCE, error -> Unit.INSTANCE, error -> Unit.INSTANCE,
            () -> listener, 0, (address, local) -> address.isLoopbackAddress(),
            report -> Unit.INSTANCE, address -> false, () -> null);
        try {
            server.reconcile(List.of(binding));
            System.out.println(listener.getLocalPort());
            System.out.flush();
            System.in.read();
        } finally { server.close(); }
    }
}
