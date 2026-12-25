package com.mcpmc;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mcpmc.mixin.KeyboardInvoker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.java_websocket.WebSocket;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;

/**
 * Manages client tick counter, wait_ticks futures, time-bounded set_movement key holds,
 * press_key holdTicks releases, and multi-tick attack_block progress.
 * All KeyBinding, input, and world mutations run strictly on the Render/Client thread.
 */
public class McpTickController {
    private static final int MAX_WAIT_TICKS = 400;
    private static final int MAX_MOVEMENT_MS = 5000;
    private static final int MAX_HOLD_TICKS = 40;
    private static final int MAX_ATTACK_TICKS = 200;

    private static long tickCounter = 0L;
    private static final List<TickWaiter> WAITERS = new ArrayList<>();
    private static final List<ActiveKeyHold> KEY_HOLDS = new ArrayList<>();
    private static ActiveMovement activeMovement = null;
    private static ActiveBlockBreak activeBlockBreak = null;

    private static final ScheduledExecutorService RELEASE_TIMER =
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "MCP-Movement-ReleaseTimer");
            t.setDaemon(true);
            return t;
        });

    private static final class TickWaiter {
        final long targetTick;
        final String reqId;
        final CompletableFuture<String> future;

        TickWaiter(long targetTick, String reqId, CompletableFuture<String> future) {
            this.targetTick = targetTick;
            this.reqId = reqId;
            this.future = future;
        }
    }

    private static final class ActiveMovement {
        final WebSocket owner;
        final String reqId;
        final int durationMs;
        final long deadlineNanos;
        final List<KeyBinding> pressedKeys;
        final List<String> keyNames;
        final CompletableFuture<String> future;
        ScheduledFuture<?> fallbackTimer;
        boolean finished = false;

        ActiveMovement(
            WebSocket owner,
            String reqId,
            int durationMs,
            long deadlineNanos,
            List<KeyBinding> pressedKeys,
            List<String> keyNames,
            CompletableFuture<String> future
        ) {
            this.owner = owner;
            this.reqId = reqId;
            this.durationMs = durationMs;
            this.deadlineNanos = deadlineNanos;
            this.pressedKeys = pressedKeys;
            this.keyNames = keyNames;
            this.future = future;
        }
    }

    private static final class ActiveKeyHold {
        final WebSocket owner;
        final String reqId;
        final String keyName;
        final int keyCode;
        final int modifiers;
        final int holdTicks;
        final KeyInput keyInput;
        final long releaseAtTick;
        final CompletableFuture<String> future;
        boolean released = false;

        ActiveKeyHold(
            WebSocket owner,
            String reqId,
            String keyName,
            int keyCode,
            int modifiers,
            int holdTicks,
            KeyInput keyInput,
            long releaseAtTick,
            CompletableFuture<String> future
        ) {
            this.owner = owner;
            this.reqId = reqId;
            this.keyName = keyName;
            this.keyCode = keyCode;
            this.modifiers = modifiers;
            this.holdTicks = holdTicks;
            this.keyInput = keyInput;
            this.releaseAtTick = releaseAtTick;
            this.future = future;
        }
    }

    private static final class ActiveBlockBreak {
        final WebSocket owner;
        final String reqId;
        final BlockPos pos;
        final Direction face;
        final int totalTicks;
        int elapsedTicks = 1;
        final CompletableFuture<String> future;
        boolean finished = false;

        ActiveBlockBreak(
            WebSocket owner,
            String reqId,
            BlockPos pos,
            Direction face,
            int totalTicks,
            CompletableFuture<String> future
        ) {
            this.owner = owner;
            this.reqId = reqId;
            this.pos = pos;
            this.face = face;
            this.totalTicks = totalTicks;
            this.future = future;
        }
    }

    public static long getTickCounter() {
        return tickCounter;
    }

    /** Called every client tick on the Render thread via ClientTickEvents.END_CLIENT_TICK. */
    public static void onEndClientTick(MinecraftClient mc) {
        tickCounter++;

        // 1. Movement session check
        if (activeMovement != null && !activeMovement.finished) {
            if (mc.player == null || mc.world == null) {
                finishMovement(mc, "WORLD_LEFT");
            } else if (mc.currentScreen != null) {
                finishMovement(mc, "SCREEN_OPENED");
            } else if (System.nanoTime() >= activeMovement.deadlineNanos) {
                finishMovement(mc, "COMPLETED");
            } else {
                for (KeyBinding key : activeMovement.pressedKeys) {
                    key.setPressed(true);
                }
            }
        }

        // 2. Held key releases
        if (!KEY_HOLDS.isEmpty()) {
            for (int i = KEY_HOLDS.size() - 1; i >= 0; i--) {
                ActiveKeyHold hold = KEY_HOLDS.get(i);
                if (hold.released || tickCounter >= hold.releaseAtTick) {
                    KEY_HOLDS.remove(i);
                    releaseKeyHold(mc, hold, "COMPLETED");
                }
            }
        }

        // 3. Multi-tick block breaking
        if (activeBlockBreak != null && !activeBlockBreak.finished) {
            ActiveBlockBreak brk = activeBlockBreak;
            if (mc.player == null || mc.world == null || mc.interactionManager == null) {
                finishBlockBreak(mc, "WORLD_LEFT", false);
            } else if (mc.currentScreen != null) {
                finishBlockBreak(mc, "SCREEN_OPENED", false);
            } else if (mc.world.getBlockState(brk.pos).isAir()) {
                finishBlockBreak(mc, "BROKEN", true);
            } else if (mc.player.getEyePos().distanceTo(Vec3d.ofCenter(brk.pos)) > 4.5) {
                finishBlockBreak(mc, "OUT_OF_RANGE", false);
            } else if (brk.elapsedTicks >= brk.totalTicks) {
                finishBlockBreak(mc, "COMPLETED", mc.world.getBlockState(brk.pos).isAir());
            } else {
                mc.interactionManager.updateBlockBreakingProgress(brk.pos, brk.face);
                brk.elapsedTicks++;
                if (mc.world.getBlockState(brk.pos).isAir()) {
                    finishBlockBreak(mc, "BROKEN", true);
                } else if (brk.elapsedTicks >= brk.totalTicks) {
                    finishBlockBreak(mc, "COMPLETED", false);
                }
            }
        }

        // 4. Tick waiters
        if (!WAITERS.isEmpty()) {
            List<TickWaiter> ready = null;
            for (int i = WAITERS.size() - 1; i >= 0; i--) {
                TickWaiter w = WAITERS.get(i);
                if (w.future.isDone()) {
                    WAITERS.remove(i);
                } else if (tickCounter >= w.targetTick) {
                    if (ready == null) ready = new ArrayList<>();
                    ready.add(w);
                    WAITERS.remove(i);
                }
            }
            if (ready != null) {
                for (TickWaiter w : ready) {
                    if (!w.future.isDone()) {
                        w.future.complete(McpProtocol.success(w.reqId, buildTickSummary(mc)));
                    }
                }
            }
        }
    }

    /** Must be called on Render thread. */
    public static void registerWaitTicks(MinecraftClient mc, String reqId, int count, CompletableFuture<String> future) {
        int clamped = Math.max(1, Math.min(count, MAX_WAIT_TICKS));
        long target = tickCounter + clamped;
        WAITERS.add(new TickWaiter(target, reqId, future));
    }

    /** Must be called on Render thread. */
    public static void startKeyHold(
        MinecraftClient mc,
        WebSocket owner,
        String reqId,
        String keyName,
        int keyCode,
        int modifiers,
        int holdTicks,
        KeyInput keyInput,
        CompletableFuture<String> future
    ) {
        int clamped = Math.max(1, Math.min(holdTicks, MAX_HOLD_TICKS));
        ActiveKeyHold hold = new ActiveKeyHold(
            owner, reqId, keyName, keyCode, modifiers, clamped, keyInput, tickCounter + clamped, future
        );
        KEY_HOLDS.add(hold);
    }

    /** Must be called on Render thread. */
    public static void startAttackBlock(
        MinecraftClient mc,
        WebSocket owner,
        String reqId,
        JsonObject params,
        CompletableFuture<String> future
    ) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_NOT_IN_WORLD, "Người chơi chưa tham gia thế giới."));
            return;
        }
        if (params == null || !params.has("x") || !params.has("y") || !params.has("z")) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS, "Thiếu tham số tọa độ 'x', 'y' hoặc 'z'."));
            return;
        }

        int x, y, z;
        int durationTicks = 1;
        try {
            x = params.get("x").getAsInt();
            y = params.get("y").getAsInt();
            z = params.get("z").getAsInt();
            if (params.has("durationTicks")) {
                durationTicks = params.get("durationTicks").getAsInt();
            }
        } catch (Exception e) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS, "Tọa độ và 'durationTicks' phải là số nguyên."));
            return;
        }
        durationTicks = Math.max(1, Math.min(durationTicks, MAX_ATTACK_TICKS));

        BlockPos pos = new BlockPos(x, y, z);
        Vec3d eyePos = mc.player.getEyePos();
        Vec3d center = Vec3d.ofCenter(pos);
        double dist = eyePos.distanceTo(center);
        if (dist > 4.5) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_OUT_OF_RANGE,
                "Khoảng cách tới khối (" + Math.round(dist * 10.0) / 10.0 + "m) vượt quá tầm với cho phép 4.5 block."));
            return;
        }

        Direction face = null;
        if (params.has("direction") && !params.get("direction").isJsonNull()) {
            try {
                face = Direction.valueOf(params.get("direction").getAsString().toUpperCase(Locale.ROOT));
            } catch (Exception ignored) {}
        }
        if (face == null) {
            face = Direction.getFacing(eyePos.x - center.x, eyePos.y - center.y, eyePos.z - center.z);
        }

        // Aim player gaze & headYaw toward block center
        double dx = center.x - eyePos.x;
        double dy = center.y - eyePos.y;
        double dz = center.z - eyePos.z;
        double distXZ = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, distXZ));
        mc.player.setYaw(yaw);
        mc.player.setHeadYaw(yaw);
        mc.player.setPitch(pitch);

        // Cancel any previous block break session
        if (activeBlockBreak != null) {
            finishBlockBreak(mc, "REPLACED", false);
        }

        boolean started = mc.interactionManager.attackBlock(pos, face);
        boolean brokenNow = mc.world.getBlockState(pos).isAir();

        if (durationTicks == 1 || brokenNow) {
            JsonObject res = new JsonObject();
            res.addProperty("attacked", started);
            res.addProperty("broken", brokenNow);
            res.addProperty("durationTicks", 1);
            res.addProperty("direction", face.asString().toUpperCase(Locale.ROOT));
            JsonObject posObj = new JsonObject();
            posObj.addProperty("x", x);
            posObj.addProperty("y", y);
            posObj.addProperty("z", z);
            res.add("pos", posObj);
            future.complete(McpProtocol.success(reqId, res));
            return;
        }

        activeBlockBreak = new ActiveBlockBreak(owner, reqId, pos, face, durationTicks, future);
    }

    /** Must be called on Render thread. */
    public static void startMovement(
        MinecraftClient mc,
        WebSocket owner,
        String reqId,
        JsonObject params,
        CompletableFuture<String> future
    ) {
        if (mc.player == null || mc.world == null) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_NOT_IN_WORLD, "Người chơi chưa tham gia thế giới."));
            return;
        }
        if (mc.currentScreen != null) {
            JsonObject res = new JsonObject();
            res.addProperty("completed", false);
            res.addProperty("reason", "SCREEN_OPENED");
            res.addProperty("durationMs", 0);
            res.add("keys", new JsonArray());
            future.complete(McpProtocol.success(reqId, res));
            return;
        }

        boolean forward = getBool(params, "forward", false);
        boolean back = getBool(params, "back", false);
        boolean left = getBool(params, "left", false);
        boolean right = getBool(params, "right", false);
        boolean jump = getBool(params, "jump", false);
        boolean sneak = getBool(params, "sneak", false);
        boolean sprint = getBool(params, "sprint", false);

        int durationMs = 500;
        if (params.has("durationMs")) {
            try {
                durationMs = params.get("durationMs").getAsInt();
            } catch (Exception e) {
                future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS, "Tham số 'durationMs' phải là số nguyên."));
                return;
            }
        }
        durationMs = Math.max(50, Math.min(durationMs, MAX_MOVEMENT_MS));

        if (activeMovement != null) {
            finishMovement(mc, "REPLACED");
        }

        List<KeyBinding> keys = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (forward) { keys.add(mc.options.forwardKey); names.add("forward"); }
        if (back)    { keys.add(mc.options.backKey);    names.add("back"); }
        if (left)    { keys.add(mc.options.leftKey);    names.add("left"); }
        if (right)   { keys.add(mc.options.rightKey);   names.add("right"); }
        if (jump)    { keys.add(mc.options.jumpKey);    names.add("jump"); }
        if (sneak)   { keys.add(mc.options.sneakKey);   names.add("sneak"); }
        if (sprint)  { keys.add(mc.options.sprintKey);  names.add("sprint"); }

        if (keys.isEmpty()) {
            JsonObject res = new JsonObject();
            res.addProperty("completed", true);
            res.addProperty("reason", "NO_KEYS");
            res.addProperty("durationMs", 0);
            res.add("keys", new JsonArray());
            future.complete(McpProtocol.success(reqId, res));
            return;
        }

        for (KeyBinding key : keys) {
            key.setPressed(true);
        }

        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(durationMs);
        ActiveMovement session = new ActiveMovement(owner, reqId, durationMs, deadlineNanos, keys, names, future);
        activeMovement = session;

        // Safety timer guarantees keys are released on Render thread even if client tick stalls
        session.fallbackTimer = RELEASE_TIMER.schedule(() -> {
            mc.execute(() -> {
                if (activeMovement == session && !session.finished) {
                    finishMovement(mc, "COMPLETED");
                }
            });
        }, durationMs, TimeUnit.MILLISECONDS);
    }

    /** Releases movement keys, key holds, and block breaking owned by closing WebSocket connection. */
    public static void releaseIfOwned(WebSocket conn) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        mc.execute(() -> {
            if (activeMovement != null && !activeMovement.finished && activeMovement.owner == conn) {
                finishMovement(mc, "DISCONNECTED");
            }
            for (int i = KEY_HOLDS.size() - 1; i >= 0; i--) {
                ActiveKeyHold hold = KEY_HOLDS.get(i);
                if (hold.owner == conn) {
                    KEY_HOLDS.remove(i);
                    releaseKeyHold(mc, hold, "DISCONNECTED");
                }
            }
            if (activeBlockBreak != null && !activeBlockBreak.finished && activeBlockBreak.owner == conn) {
                finishBlockBreak(mc, "DISCONNECTED", false);
            }
        });
    }

    /** Backward-compatible alias. */
    public static void releaseMovementIfOwned(WebSocket conn) {
        releaseIfOwned(conn);
    }

    /** Releases all held keys, breaks, and waiters on shutdown (Render thread). */
    public static void onClientStopping(MinecraftClient mc) {
        if (activeMovement != null) {
            finishMovement(mc, "CLIENT_STOPPING");
        }
        for (int i = KEY_HOLDS.size() - 1; i >= 0; i--) {
            ActiveKeyHold hold = KEY_HOLDS.remove(i);
            releaseKeyHold(mc, hold, "CLIENT_STOPPING");
        }
        if (activeBlockBreak != null) {
            finishBlockBreak(mc, "CLIENT_STOPPING", false);
        }
        for (TickWaiter w : WAITERS) {
            if (!w.future.isDone()) {
                w.future.complete(McpProtocol.error(w.reqId, McpProtocol.ERR_INTERNAL, "Minecraft client đang dừng."));
            }
        }
        WAITERS.clear();
        RELEASE_TIMER.shutdownNow();
    }

    private static void releaseKeyHold(MinecraftClient mc, ActiveKeyHold hold, String reason) {
        if (hold.released) return;
        hold.released = true;
        try {
            if (mc.keyboard != null && mc.getWindow() != null) {
                ((KeyboardInvoker) mc.keyboard).mcpmc$onKey(mc.getWindow().getHandle(), GLFW.GLFW_RELEASE, hold.keyInput);
            }
        } catch (Throwable ignored) {}

        if (!hold.future.isDone()) {
            JsonObject res = new JsonObject();
            res.addProperty("pressed", true);
            res.addProperty("key", hold.keyName);
            res.addProperty("keyCode", hold.keyCode);
            res.addProperty("modifiers", hold.modifiers);
            res.addProperty("holdTicks", hold.holdTicks);
            res.addProperty("reason", reason);
            res.addProperty("screenClass", mc.currentScreen != null ? mc.currentScreen.getClass().getSimpleName() : "NONE");
            hold.future.complete(McpProtocol.success(hold.reqId, res));
        }
    }

    private static void finishBlockBreak(MinecraftClient mc, String reason, boolean broken) {
        ActiveBlockBreak brk = activeBlockBreak;
        if (brk == null || brk.finished) return;
        brk.finished = true;
        activeBlockBreak = null;

        try {
            if (mc.interactionManager != null) {
                mc.interactionManager.cancelBlockBreaking();
            }
        } catch (Throwable ignored) {}

        if (!brk.future.isDone()) {
            JsonObject res = new JsonObject();
            res.addProperty("attacked", true);
            res.addProperty("broken", broken);
            res.addProperty("reason", reason);
            res.addProperty("durationTicks", brk.elapsedTicks);
            res.addProperty("direction", brk.face.asString().toUpperCase(Locale.ROOT));
            JsonObject posObj = new JsonObject();
            posObj.addProperty("x", brk.pos.getX());
            posObj.addProperty("y", brk.pos.getY());
            posObj.addProperty("z", brk.pos.getZ());
            res.add("pos", posObj);
            brk.future.complete(McpProtocol.success(brk.reqId, res));
        }
    }

    private static void finishMovement(MinecraftClient mc, String reason) {
        ActiveMovement session = activeMovement;
        if (session == null || session.finished) return;
        session.finished = true;
        activeMovement = null;

        if (session.fallbackTimer != null) {
            session.fallbackTimer.cancel(false);
        }

        try {
            for (KeyBinding key : session.pressedKeys) {
                key.setPressed(false);
            }
            if (mc.options != null) {
                mc.options.forwardKey.setPressed(false);
                mc.options.backKey.setPressed(false);
                mc.options.leftKey.setPressed(false);
                mc.options.rightKey.setPressed(false);
                mc.options.jumpKey.setPressed(false);
                mc.options.sneakKey.setPressed(false);
                mc.options.sprintKey.setPressed(false);
            }
        } catch (Throwable ignored) {}

        if (!session.future.isDone()) {
            JsonObject res = new JsonObject();
            res.addProperty("completed", "COMPLETED".equals(reason));
            res.addProperty("reason", reason);
            res.addProperty("durationMs", session.durationMs);
            JsonArray arr = new JsonArray();
            for (String n : session.keyNames) arr.add(n);
            res.add("keys", arr);
            if (mc.player != null) {
                JsonObject pos = new JsonObject();
                pos.addProperty("x", round2(mc.player.getX()));
                pos.addProperty("y", round2(mc.player.getY()));
                pos.addProperty("z", round2(mc.player.getZ()));
                res.add("pos", pos);
            }
            session.future.complete(McpProtocol.success(session.reqId, res));
        }
    }

    public static JsonObject buildTickSummary(MinecraftClient mc) {
        JsonObject summary = new JsonObject();
        summary.addProperty("tick", tickCounter);
        if (mc.player != null) {
            JsonObject pos = new JsonObject();
            pos.addProperty("x", round2(mc.player.getX()));
            pos.addProperty("y", round2(mc.player.getY()));
            pos.addProperty("z", round2(mc.player.getZ()));
            summary.add("pos", pos);
        } else {
            summary.add("pos", null);
        }
        summary.addProperty("chatCount", McpChatBuffer.size());
        summary.addProperty("screenClass", mc.currentScreen != null ? mc.currentScreen.getClass().getSimpleName() : "NONE");
        return summary;
    }

    private static boolean getBool(JsonObject obj, String key, boolean fallback) {
        if (obj == null || !obj.has(key)) return fallback;
        try {
            return obj.get(key).getAsBoolean();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
