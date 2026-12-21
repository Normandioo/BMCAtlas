package com.normandioo.bmcatlas;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.glfw.GLFW;

/**
 * The few game calls that differ between Minecraft versions. This is the 1.21.11 version; the 26.x build swaps this
 * file for port26/Compat.java (see tools/port26.py), so the rest of the mod is the same source for every version.
 */
final class Compat {
    private Compat() {}

    static Screen screen(Minecraft mc) {
        return mc.screen;
    }

    static void setScreen(Minecraft mc, Screen s) {
        mc.setScreen(s);
    }

    static void overlay(Minecraft mc, Component c) {
        mc.gui.setOverlayMessage(c, false);
    }

    static boolean hideGui(Minecraft mc) {
        return mc.options.hideGui;
    }

    /** Raw left mouse button state, polled from the window system (works while the cursor is grabbed). */
    static boolean leftDown(Minecraft mc) {
        return GLFW.glfwGetMouseButton(mc.getWindow().handle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
    }

    static KeyMapping key(String name, int key, KeyMapping.Category category) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping(name, InputConstants.Type.KEYSYM, key, category));
    }

    static void face(GuiGraphics g, AbstractClientPlayer player, int x, int y, int size) {
        PlayerFaceRenderer.draw(g, player.getSkin(), x, y, size);
    }

    /** Biome tint of a block, or -1. */
    static int tint(BlockState state, Level level, BlockPos pos) {
        return Minecraft.getInstance().getBlockColors().getColor(state, level, pos, 0);
    }

    static void setClipboard(Minecraft mc, String text) {
        mc.keyboardHandler.setClipboard(text);
    }

    /** The "bmcatlas:sync" channel: what the server's BmcWar plugin sends this mod (see ServerSync). The bytes are a JSON text. */
    record SyncPayload(byte[] data) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        static final Type<SyncPayload> TYPE = new Type<>(net.minecraft.resources.Identifier.fromNamespaceAndPath(BmcAtlasClient.MOD_ID, "sync"));
        static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.FriendlyByteBuf, SyncPayload> CODEC = net.minecraft.network.codec.StreamCodec.of(
                (buf, p) -> buf.writeBytes(p.data()),
                buf -> {
                    byte[] b = new byte[buf.readableBytes()];
                    buf.readBytes(b);
                    return new SyncPayload(b);
                });

        @Override
        public Type<? extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Listens on the "bmcatlas:sync" channel; the handler runs on the game thread with each message's bytes. */
    static void registerSync(java.util.function.Consumer<byte[]> handler) {
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playS2C().register(SyncPayload.TYPE, SyncPayload.CODEC);
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playC2S().register(SyncPayload.TYPE, SyncPayload.CODEC);   // the mod's version, back to the plugin
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(SyncPayload.TYPE, (payload, context) -> handler.accept(payload.data()));
    }

    /** Sends bytes to the server on the "bmcatlas:sync" channel, when the server listens on it (it has the BmcWar plugin). */
    static void sendSync(byte[] data) {
        if (net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(SyncPayload.TYPE)) {
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new SyncPayload(data));
        }
    }

    // ---- video export (plan phase 0: these are what the export will call; nothing calls them yet)

    /** The image the game draws each frame into, interface included: what F2 saves. */
    static com.mojang.blaze3d.pipeline.RenderTarget mainTarget(Minecraft mc) {
        return mc.getMainRenderTarget();
    }

    /** A captured frame: ints 0xAABBGGRR (the alpha may be anything), top row first. */
    interface Pixels {
        void accept(int[] abgr, int w, int h);
    }

    /**
     * Reads the frame in the main target, asynchronously (the GPU copies it). As the game's Screenshot.takeScreenshot does, but
     * copying whole rows: that one goes pixel by pixel on the game thread, several ms per frame.
     */
    static void grabFrame(Minecraft mc, Pixels done) {
        com.mojang.blaze3d.pipeline.RenderTarget target = mainTarget(mc);
        com.mojang.blaze3d.textures.GpuTexture texture = target.getColorTexture();
        int w = target.width, h = target.height;
        if (texture == null || texture.getFormat().pixelSize() != 4) throw new IllegalStateException("unexpected main target");
        var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
        var buffer = device.createBuffer(() -> "BMC Atlas frame", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_MAP_READ, 4L * w * h);
        device.createCommandEncoder().copyTextureToBuffer(texture, buffer, 0, () -> {
            Perf.begin("copy frame");
            int[] px = new int[w * h];
            try (buffer; var view = device.createCommandEncoder().mapBuffer(buffer, true, false)) {
                java.nio.IntBuffer in = view.data().order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
                for (int y = 0; y < h; y++) in.get((h - 1 - y) * w, px, y * w, w);   // the GPU gives the bottom row first
            }
            Perf.end("copy frame");
            done.accept(px, w, h);
        }, 0);
    }

    /**
     * Runs the task at the start of the next frame: the game runs its queued tasks before it clears the main target and draws
     * again, so the frame drawn now (with its interface) is complete in the target. schedule() always queues; execute() would
     * run it at once when called from the game thread.
     */
    static void afterFrame(Minecraft mc, Runnable task) {
        mc.schedule(task);
    }
}
