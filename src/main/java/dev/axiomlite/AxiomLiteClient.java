package dev.axiomlite;

import java.util.ArrayDeque;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Dig tool. Hold left-click and every block in a sphere around the one you're looking at is broken
 * using normal vanilla "start destroy" packets, so it works on any server/Realm where you are in
 * creative mode. Blocks outside normal reach are skipped (the server would reject them anyway).
 */
public class AxiomLiteClient implements ClientModInitializer {
    static final double REACH = 4.5;
    static final int MAX_RADIUS = 4, PER_TICK = 40;

    static boolean active;
    static int radius = 2, ticks;
    static Direction face = Direction.UP;
    static KeyMapping toggle, up, down;
    static final ArrayDeque<BlockPos> queue = new ArrayDeque<>();

    static KeyMapping key(String n, int k, KeyMapping.Category cat) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.axiomlite." + n, k, cat));
    }

    @Override
    public void onInitializeClient() {
        var cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("axiomlite", "main"));
        toggle = key("toggle", 92, cat); // backslash
        up = key("rup", 93, cat);        // ]
        down = key("rdown", 91, cat);    // [

        ClientTickEvents.END_CLIENT_TICK.register(AxiomLiteClient::onTick);
        ClientPreAttackCallback.EVENT.register((c, p, n) -> active); // cancel vanilla single-block attack
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS,
                Identifier.fromNamespaceAndPath("axiomlite", "panel"), AxiomLiteClient::hud);
    }

    static void msg(Minecraft mc, String s) {
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(s));
    }

    static void setActive(Minecraft mc, boolean on) {
        if (on && !mc.player.isCreative()) { msg(mc, "Dig Tool needs creative mode (instant break)."); return; }
        active = on;
        queue.clear();
        msg(mc, "Dig Tool " + (on ? "ON" : "OFF"));
    }

    static BlockHitResult ray(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(mc.player.getLookAngle().scale(REACH));
        HitResult r = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return r instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK ? b : null;
    }

    static void enqueue(Minecraft mc, BlockHitResult hit) {
        Vec3 eye = mc.player.getEyePosition();
        BlockPos c = hit.getBlockPos();
        face = hit.getDirection();
        int r = radius, rr = r * r + r;
        for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) {
            if (x * x + y * y + z * z > rr) continue;
            BlockPos p = c.offset(x, y, z);
            if (eye.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) > REACH * REACH) continue;
            BlockState s = mc.level.getBlockState(p);
            if (s.isAir() || s.is(Blocks.BEDROCK) || s.getDestroySpeed(mc.level, p) < 0) continue;
            queue.add(p);
        }
    }

    static void onTick(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) { active = false; queue.clear(); return; }
        while (toggle.consumeClick()) setActive(mc, !active);
        if (!active) { while (up.consumeClick()) { } while (down.consumeClick()) { } return; }
        if (!mc.player.isCreative()) { setActive(mc, false); return; }
        ticks++;

        while (up.consumeClick()) radius = Math.min(MAX_RADIUS, radius + 1);
        while (down.consumeClick()) radius = Math.max(1, radius - 1);

        boolean atk = mc.mouseHandler.isMouseGrabbed() && mc.options.keyAttack.isDown();
        if (!atk) queue.clear();

        BlockHitResult hit = ray(mc);
        if (atk && hit != null && queue.isEmpty() && ticks % 3 == 0) enqueue(mc, hit);

        for (int i = 0; i < PER_TICK && !queue.isEmpty(); i++) mc.gameMode.startDestroyBlock(queue.poll(), face);

        if (hit != null && ticks % 4 == 0) preview(mc, hit.getBlockPos());
    }

    static void preview(Minecraft mc, BlockPos c) {
        double cx = c.getX() + 0.5, cy = c.getY() + 0.5, cz = c.getZ() + 0.5;
        for (int i = 0; i < 20; i++) {
            double a = i * Math.PI * 2 / 20, s = Math.sin(a) * radius, co = Math.cos(a) * radius;
            mc.level.addParticle(ParticleTypes.END_ROD, cx + co, cy, cz + s, 0, 0, 0);
            mc.level.addParticle(ParticleTypes.END_ROD, cx + co, cy + s, cz, 0, 0, 0);
            mc.level.addParticle(ParticleTypes.END_ROD, cx, cy + co, cz + s, 0, 0, 0);
        }
    }

    static void hud(GuiGraphicsExtractor g, net.minecraft.client.DeltaTracker dt) {
        if (!active) return;
        var mc = Minecraft.getInstance();
        g.fill(4, 30, 120, 58, 0xCC1E1E1E);
        g.text(mc.font, "Dig Tool", 8, 34, 0xFFFFFFFF, true);
        g.text(mc.font, "Radius: " + radius + "  ([ ])", 8, 46, 0xFFAAAAAA, true);
    }
}
