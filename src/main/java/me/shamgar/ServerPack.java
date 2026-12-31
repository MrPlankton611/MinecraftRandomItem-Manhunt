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
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.IntUnaryOperator;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * What players download when they join: the font of the item roll and, if there are any, the songs.
 * It is sent through the normal Minecraft port. Everything also works without it, only not as nicely.
 */
public class ServerPack implements Listener {

    private static final UUID PACK_ID = UUID.fromString("6d616365-6d75-4369-8c00-6d636d616e68");
    private static final Key LISTENER = Key.key("mcmanhunt", "pack_download");

    private final McManhunt plugin;
    private final Set<UUID> loaded = ConcurrentHashMap.newKeySet(); // players who have the pack
    private final Set<PackHandler> handlers = ConcurrentHashMap.newKeySet(); // connections we still look at
    private String sha1; // of the pack, null while there is none
    private Component prompt;

    public ServerPack(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** Builds the pack and starts offering it. The songs are Ogg Vorbis files by the name of their sound. */
    public void enable(Map<String, byte[]> songs) {
        prompt = Component.text("§6Makes the item rolls bigger and smoother" + (songs.isEmpty() ? "." : ", and has the §e♪ music §6for maces and netherite swords."));
        try {
            byte[] zip = buildPack(songs, ItemRoll.possibleItems(plugin));
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip));
            listen(hash, zip);
            sha1 = hash;
            plugin.getLogger().info("Resource pack ready (" + zip.length / 1024 + " KB" + ", " + songs.size() + " songs and parts).");
        } catch (IOException | GeneralSecurityException | ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not set up the resource pack, players will do without it: " + e);
            return;
        }
        Bukkit.getOnlinePlayers().forEach(this::offerPack); // after a reload
    }

    public void disable() {
        if (sha1 == null) return;
        sha1 = null;
        loaded.clear();
        try {
            holder().getMethod("removeListener", Key.class).invoke(null, LISTENER);
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not stop the resource pack download: " + e);
        }
        handlers.forEach(PackHandler::detach);
    }

    /** Whether the player's client uses the pack right now. */
    public boolean has(Player player) {
        return loaded.contains(player.getUniqueId());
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
                .prompt(prompt).required(false).build());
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

    /** Always the same bytes for the same songs and items, so players only download it once. */
    static byte[] buildPack(Map<String, byte[]> songs, Collection<Material> items) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            // 104 is the format of 26.4.1; nothing in here depends on it, so later versions are fine too
            addEntry(zip, "pack.mcmeta", """
                    {"pack": {"description": "McManhunt", "min_format": 104, "max_format": 9999}}
                    """.getBytes(StandardCharsets.UTF_8));
            addEntry(zip, "assets/mcmanhunt/font/roll.json", RollFont.file(items));
            addEntry(zip, "assets/mcmanhunt/textures/line.png", png(24, 2, x -> 0xFFFFFFFF));
            for (int i = 0; i < RollFont.SHADES; i++) {
                int shade = i;
                addEntry(zip, "assets/mcmanhunt/textures/shade_" + i + ".png",
                        png(RollFont.SHADE_WIDTH, RollFont.SHADE_HEIGHT, x -> RollFont.shadeAlpha(shade, x) << 24));
            }
            // The roll is the name of a green boss bar, and the bar itself would only be in the way. Nothing in the
            // game uses green ones.
            for (String part : new String[]{"background", "progress"}) {
                addEntry(zip, "assets/minecraft/textures/gui/sprites/boss_bar/green_" + part + ".png", png(182, 5, x -> 0));
            }
            addEntry(zip, "assets/mcmanhunt/sounds.json", songs.keySet().stream()
                    .map(name -> "\"" + name + "\": {\"sounds\": [{\"name\": \"mcmanhunt:" + name + "\", \"stream\": true}]}")
                    .collect(Collectors.joining(",\n", "{", "}")).getBytes(StandardCharsets.UTF_8));
            for (Map.Entry<String, byte[]> song : songs.entrySet()) {
                addEntry(zip, "assets/mcmanhunt/sounds/" + song.getKey() + ".ogg", song.getValue());
            }
        }
        return bytes.toByteArray();
    }

    /** A picture that has one colour in every column. */
    private static byte[] png(int width, int height, IntUnaryOperator argb) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < width; x++) for (int y = 0; y < height; y++) image.setRGB(x, y, argb.applyAsInt(x));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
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
