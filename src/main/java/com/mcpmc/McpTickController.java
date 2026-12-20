package com.mcpmc;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import org.java_websocket.WebSocket;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/**
 * Manages client tick counter, wait_ticks futures, and time-bounded set_movement key holds.
 * All KeyBinding mutations and tick callbacks run strictly on the Render/Client thread.
 */
public class McpTickController {
    private static final int MAX_WAIT_TICKS = 400;
    private static final int MAX_MOVEMENT_MS = 5000;

    private static long tickCounter = 0L;
    private static final List<TickWaiter> WAITERS = new ArrayList<>();
    private static ActiveMovement activeMovement = null;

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

    public static long getTickCounter() {
        return tickCounter;
    }

    /** Called every client tick on the Render thread via ClientTickEvents.END_CLIENT_TICK. */
    public static void onEndClientTick(MinecraftClient mc) {
        tickCounter++;

        // Complete movement if deadline reached
        if (activeMovement != null && !activeMovement.finished) {
            if (mc.player == null || mc.world == null) {
                finishMovement(mc, "WORLD_LEFT");
            } else if (System.nanoTime() >= activeMovement.deadlineNanos) {
                finishMovement(mc, "COMPLETED");
            } else {
                // Keep keys asserted for the requested duration
                for (KeyBinding key : activeMovement.pressedKeys) {
                    key.setPressed(true);
                }
            }
        }

        // Complete any tick waiters that have reached their target tick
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

        // Release any previous movement session before starting a new one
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

        // Safety timer guarantees keys are released on Render thread even if client tick slows down or stalls
        session.fallbackTimer = RELEASE_TIMER.schedule(() -> {
            mc.execute(() -> {
                if (activeMovement == session && !session.finished) {
                    finishMovement(mc, "COMPLETED");
                }
            });
        }, durationMs, TimeUnit.MILLISECONDS);
    }

    /** Releases all currently held movement keys if owned by the closing connection (safe from any thread). */
    public static void releaseMovementIfOwned(WebSocket conn) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        mc.execute(() -> {
            if (activeMovement != null && !activeMovement.finished && activeMovement.owner == conn) {
                finishMovement(mc, "DISCONNECTED");
            }
        });
    }

    /** Releases all movement keys and cancels waiters on shutdown (Render thread). */
    public static void onClientStopping(MinecraftClient mc) {
        if (activeMovement != null) {
            finishMovement(mc, "CLIENT_STOPPING");
        }
        // Fail any pending tick waiters gracefully
        for (TickWaiter w : WAITERS) {
            if (!w.future.isDone()) {
                w.future.complete(McpProtocol.error(w.reqId, McpProtocol.ERR_INTERNAL, "Minecraft client đang dừng."));
            }
        }
        WAITERS.clear();
        RELEASE_TIMER.shutdownNow();
    }

    /** Always releases held keys on the Render thread and completes the movement future. */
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
            // Extra safeguard: ensure all 7 movement keys are released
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
