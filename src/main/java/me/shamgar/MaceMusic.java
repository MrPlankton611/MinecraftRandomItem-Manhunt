package me.shamgar;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The song everyone hears when someone gets a mace. The server owner puts it in the plugin folder as
 * mace_music.ogg; players get it as a resource pack, downloaded through the normal Minecraft port.
 * Whoever doesn't have the pack hears a music disc instead.
 */
public class MaceMusic implements Listener {

    private static final UUID PACK_ID = UUID.fromString("6d616365-6d75-4369-8c00-6d636d616e68");
    private static final Key LISTENER = Key.key("mcmanhunt", "pack_download");
    private static final Sound SONG = Sound.sound(
            Key.key("mcmanhunt", "mace_music"), Sound.Source.RECORD, 1000f, 1f);
    private static final Sound DISC = Sound.sound(
            Key.key("minecraft", "music_disc.pigstep"), Sound.Source.RECORD, 1000f, 1f);
    private static final Component PROMPT = Component.text(
            "§6This server plays §e♪ Chaos Construct §6by §eAzali §6when someone gets a mace.");
    private static final Component CREDIT = Component.text(
            "§6♪ Now playing: §eChaos Construct §7© Azali §8(used with permission)");

    private final McManhunt plugin;
    private final Set<UUID> loaded = ConcurrentHashMap.newKeySet(); // players who have the pack
    private final Set<PackHandler> handlers = ConcurrentHashMap.newKeySet(); // connections we still look at
    private String sha1; // of the pack, null while there is none

    public MaceMusic(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** Builds the pack and starts offering it. Without a usable song everyone just gets the disc. */
    public void enable() {
        File file = new File(plugin.getDataFolder(), "mace_music.ogg");
        if (!file.exists()) {
            plugin.getLogger().info("No mace_music.ogg in the plugin folder, a mace plays a music disc instead.");
            return;
        }
        try {
            byte[] ogg = Files.readAllBytes(file.toPath());
            if (!isOggVorbis(ogg)) {
                plugin.getLogger().warning("mace_music.ogg is not an Ogg Vorbis file (renaming an mp3 or m4a is"
                        + " not enough, it has to be converted). A mace plays a music disc instead.");
                return;
            }
            byte[] zip = buildPack(ogg);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip));
            listen(hash, zip);
            sha1 = hash;
            plugin.getLogger().info("Mace music ready (" + zip.length / 1024 + " KB pack).");
        } catch (IOException | GeneralSecurityException | ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not set up the mace music, a music disc plays instead: " + e);
            return;
        }
        Bukkit.getOnlinePlayers().forEach(this::offerPack); // after a reload
    }

    public void disable() {
        stop();
        if (sha1 == null) return;
        sha1 = null;
        loaded.clear();
        try {
            holder().getMethod("removeListener", Key.class).invoke(null, LISTENER);
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not stop the mace music download: " + e);
        }
        handlers.forEach(PackHandler::detach);
    }

    /** Plays the music for everyone, from the start. */
    public void play() {
        stop();
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean hasSong = loaded.contains(player.getUniqueId());
            // From a fixed place, because a sound on the player ends when they die. It is so far up and so loud that
            // it is the same everywhere.
            Location at = player.getLocation();
            player.playSound(hasSong ? SONG : DISC, at.getX(), at.getY() + 1000, at.getZ());
            if (hasSong) player.sendMessage(CREDIT);
        }
    }

    public void stop() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.stopSound(SoundStop.namedOnSource(SONG.name(), SONG.source()));
            player.stopSound(SoundStop.namedOnSource(DISC.name(), DISC.source()));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        loaded.remove(player.getUniqueId());
        // The question covers the whole screen, so someone who comes back into a round is asked in the lobby later
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (player.isOnline() && !plugin.getLobbyManager().isInLobby(player)) return;
            task.cancel();
            if (player.isOnline()) offerPack(player);
        }, 20L, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        loaded.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        if (!PACK_ID.equals(event.getID())) return;
        switch (event.getStatus()) {
            case ACCEPTED, DOWNLOADED -> { } // still on the way
            case SUCCESSFULLY_LOADED -> loaded.add(event.getPlayer().getUniqueId());
            default -> loaded.remove(event.getPlayer().getUniqueId());
        }
    }

    private void offerPack(Player player) {
        if (sha1 == null) return;
        String address = address(player.getConnection().getVirtualHost());
        if (address == null) address = address(InetSocketAddress.createUnresolved(Bukkit.getIp(), Bukkit.getPort()));
        if (address == null) return; // no idea how this player reaches us (e.g. a fake test player)
        URI url = URI.create("http://" + address + "/" + sha1 + ".zip");
        player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(PACK_ID, url, sha1))
                .prompt(PROMPT).required(false).build());
    }

    /** "host:port" for a URL, or null if the host is unusable. */
    static String address(InetSocketAddress typed) {
        if (typed == null) return null;
        String host = typed.getHostString();
        int end = host.indexOf('\0'); // mod loaders and proxies add their own data behind this
        if (end >= 0) host = host.substring(0, end);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        boolean ipv6 = host.contains(":");
        if (!host.matches(ipv6 ? "[0-9A-Fa-f:.]+" : "[A-Za-z0-9._-]+")) return null;
        if (typed.getPort() < 1) return null;
        return (ipv6 ? "[" + host + "]" : host) + ":" + typed.getPort();
    }

    static boolean isOggVorbis(byte[] data) {
        // The first page starts with "OggS" and holds only the codec's header
        String start = new String(data, 0, Math.min(data.length, 64), StandardCharsets.ISO_8859_1);
        return start.startsWith("OggS") && start.contains("\u0001vorbis");
    }

    /** The resource pack. Always the same bytes for the same song, so players only download it once. */
    static byte[] buildPack(byte[] ogg) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(ogg.length + 1024);
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            // 104 is the format of 26.4.1; nothing in here depends on it, so later versions are fine too
            addEntry(zip, "pack.mcmeta", """
                    {"pack": {"description": "Chaos Construct by Azali", "min_format": 104, "max_format": 9999}}
                    """.getBytes(StandardCharsets.UTF_8));
            addEntry(zip, "assets/mcmanhunt/sounds.json", """
                    {"mace_music": {"sounds": [{"name": "mcmanhunt:mace_music", "stream": true}]}}
                    """.getBytes(StandardCharsets.UTF_8));
            addEntry(zip, "assets/mcmanhunt/sounds/mace_music.ogg", ogg);
        }
        return bytes.toByteArray();
    }

    private static void addEntry(ZipOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        // Fixed time; the very first zip date (January 1980) would be stored with the time zone
        entry.setTimeLocal(LocalDateTime.of(1980, 2, 1, 0, 0));
        zip.putNextEntry(entry);
        zip.write(data);
        zip.closeEntry();
    }

    // Paper's hook for new connections is not part of paper-api, so it is reached by reflection
    private static Class<?> holder() throws ClassNotFoundException {
        return Class.forName("io.papermc.paper.network.ChannelInitializeListenerHolder");
    }

    /** Puts a PackHandler in front of every new connection. */
    private void listen(String hash, byte[] zip) throws ReflectiveOperationException {
        // Direct memory: all downloads share it instead of each copying the whole pack
        ByteBuffer pack = ByteBuffer.allocateDirect(zip.length).put(zip).flip();
        Class<?> listenerType = Class.forName("io.papermc.paper.network.ChannelInitializeListener");
        Object listener = Proxy.newProxyInstance(listenerType.getClassLoader(), new Class<?>[]{listenerType},
                (proxy, method, args) -> {
                    if (method.getName().equals("afterInitChannel")) {
                        ((Channel) args[0]).pipeline().addFirst(new PackHandler(hash, pack, handlers));
                    }
                    return null;
                });
        holder().getMethod("addListener", Key.class, listenerType).invoke(null, LISTENER, listener);
    }

    /**
     * Looks at the first bytes of a connection. "GET /" is a pack download and is answered here, anything else
     * is a Minecraft client: its bytes go on untouched and this handler removes itself.
     */
    static final class PackHandler extends ChannelInboundHandlerAdapter {

        private static final byte[] GET = "GET /".getBytes(StandardCharsets.US_ASCII);
        private static final int MAX_REQUEST = 8192;
        private static final int REQUEST_SECONDS = 10;
        private static final int DOWNLOAD_SECONDS = 300;

        private final String hash;
        private final ByteBuffer pack;
        private final Set<PackHandler> handlers;
        private ChannelHandlerContext context;
        private ByteBuf held; // received but not decided or answered yet
        private boolean http;
        private boolean answered;
        private ScheduledFuture<?> deadline;

        PackHandler(String hash, ByteBuffer pack, Set<PackHandler> handlers) {
            this.hash = hash;
            this.pack = pack;
            this.handlers = handlers;
        }

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            context = ctx;
            handlers.add(this);
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            ByteBuf in = (ByteBuf) msg; // first in the pipeline, so always raw bytes
            if (answered) {
                in.release();
                return;
            }
            if (held == null) {
                held = in;
            } else {
                ByteBuf both = ctx.alloc().buffer(held.readableBytes() + in.readableBytes());
                both.writeBytes(held).writeBytes(in);
                held.release();
                in.release();
                held = both;
            }
            if (!http) {
                int length = Math.min(GET.length, held.readableBytes());
                for (int i = 0; i < length; i++) {
                    if (held.getByte(held.readerIndex() + i) != GET[i]) {
                        ctx.pipeline().remove(this); // passes the bytes on, see handlerRemoved
                        return;
                    }
                }
                if (length < GET.length) return; // could still be either
                http = true;
                // Minecraft closes a connection it gets nothing from for 30 seconds, too soon for a slow download
                if (ctx.pipeline().get("timeout") != null) ctx.pipeline().remove("timeout");
                closeAfter(REQUEST_SECONDS);
            }
            // Wait for the whole request: closing with unread data could cut off the answer
            String request = held.toString(StandardCharsets.US_ASCII);
            if (request.contains("\r\n\r\n") || request.length() > MAX_REQUEST) {
                held.release();
                held = null;
                answer(ctx, request.startsWith("GET /" + hash + ".zip HTTP/"));
            }
        }

        private void answer(ChannelHandlerContext ctx, boolean found) {
            answered = true;
            closeAfter(DOWNLOAD_SECONDS);
            ByteBuf body = found ? Unpooled.wrappedBuffer(pack.duplicate()) : Unpooled.EMPTY_BUFFER;
            String head = "HTTP/1.1 " + (found ? "200 OK\r\nContent-Type: application/zip" : "404 Not Found")
                    + "\r\nContent-Length: " + body.readableBytes() + "\r\nConnection: close\r\n\r\n";
            ctx.write(Unpooled.copiedBuffer(head, StandardCharsets.US_ASCII));
            ctx.writeAndFlush(body).addListener(ChannelFutureListener.CLOSE);
        }

        private void closeAfter(int seconds) {
            if (deadline != null) deadline.cancel(false);
            deadline = context.executor().schedule(() -> { context.close(); }, seconds, TimeUnit.SECONDS);
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) {
            handlers.remove(this);
            if (deadline != null) deadline.cancel(false);
            if (held == null) return;
            ByteBuf bytes = held;
            held = null;
            if (http || !ctx.channel().isActive()) {
                bytes.release();
            } else {
                ctx.fireChannelRead(bytes);
                ctx.fireChannelReadComplete();
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            if (http) {
                ctx.close(); // the downloader hung up
            } else {
                ctx.fireExceptionCaught(cause);
            }
        }

        /** Gets out of the way for good, waiting until that is done (the plugin's classes go away after disable). */
        void detach() {
            if (context.executor().isShuttingDown()) return;
            context.executor().submit(() -> {
                if (http) {
                    context.close();
                } else if (!context.isRemoved()) {
                    context.pipeline().remove(this);
                }
            }).awaitUninterruptibly(1, TimeUnit.SECONDS);
        }
    }
}
