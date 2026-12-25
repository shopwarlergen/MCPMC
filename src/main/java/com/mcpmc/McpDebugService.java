package com.mcpmc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mcpmc.mixin.KeyboardInvoker;
import com.mcpmc.mixin.MouseInvoker;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.ParentElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.input.MouseInput;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.client.util.Window;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import org.java_websocket.WebSocket;
import org.lwjgl.glfw.GLFW;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;

/**
 * Debug, observation, GUI automation, and region inspection tools for AI agents.
 * World, framebuffer, GUI, and input calls run strictly on the Render thread.
 * File I/O, PNG encoding, Base64 encoding, and log regex filtering run on a daemon background executor.
 */
public class McpDebugService {
    private static final int MAX_REGION_AXIS = 16;
    private static final int DEFAULT_MAX_BLOCKS = 512;
    private static final int MAX_REGION_BLOCKS = 2048;
    private static final int DEFAULT_MAX_WIDTH = 1280;
    private static final int MIN_SCREENSHOT_WIDTH = 64;
    private static final int MAX_SCREENSHOT_WIDTH = 3840;
    private static final int DEFAULT_LOG_LINES = 120;
    private static final int MAX_LOG_LINES = 500;
    private static final int MAX_REGEX_LENGTH = 256;
    private static final int MAX_TYPE_TEXT_LENGTH = 512;
    private static final int MAX_HOLD_TICKS = 40;
    private static final long MAX_LOG_TAIL_BYTES = 1024L * 1024L;
    private static final long MAX_LOG_REGEX_NANOS = 500_000_000L; // 500ms budget

    private static final AtomicInteger IO_THREAD_IDX = new AtomicInteger(1);
    private static final ExecutorService IO_EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "MCP-IO-" + IO_THREAD_IDX.getAndIncrement());
        t.setDaemon(true);
        return t;
    });

    private static final Set<String> REGION_PROPS = Set.of(
        "facing", "waterlogged", "delay", "mode", "half", "level"
    );

    private static final Map<String, Integer> KEY_MAP = buildKeyMap();

    public static void shutdown() {
        IO_EXECUTOR.shutdownNow();
    }

    private static Map<String, Integer> buildKeyMap() {
        Map<String, Integer> m = new HashMap<>();
        for (char c = 'A'; c <= 'Z'; c++) m.put(String.valueOf(c), GLFW.GLFW_KEY_A + (c - 'A'));
        for (char c = '0'; c <= '9'; c++) m.put(String.valueOf(c), GLFW.GLFW_KEY_0 + (c - '0'));
        for (int i = 1; i <= 12; i++) m.put("F" + i, GLFW.GLFW_KEY_F1 + (i - 1));
        m.put("ESC", GLFW.GLFW_KEY_ESCAPE);
        m.put("ESCAPE", GLFW.GLFW_KEY_ESCAPE);
        m.put("ENTER", GLFW.GLFW_KEY_ENTER);
        m.put("RETURN", GLFW.GLFW_KEY_ENTER);
        m.put("SPACE", GLFW.GLFW_KEY_SPACE);
        m.put("SPACEBAR", GLFW.GLFW_KEY_SPACE);
        m.put("TAB", GLFW.GLFW_KEY_TAB);
        m.put("BACKSPACE", GLFW.GLFW_KEY_BACKSPACE);
        m.put("DELETE", GLFW.GLFW_KEY_DELETE);
        m.put("DEL", GLFW.GLFW_KEY_DELETE);
        m.put("INSERT", GLFW.GLFW_KEY_INSERT);
        m.put("INS", GLFW.GLFW_KEY_INSERT);
        m.put("HOME", GLFW.GLFW_KEY_HOME);
        m.put("END", GLFW.GLFW_KEY_END);
        m.put("PAGEUP", GLFW.GLFW_KEY_PAGE_UP);
        m.put("PAGE_UP", GLFW.GLFW_KEY_PAGE_UP);
        m.put("PAGEDOWN", GLFW.GLFW_KEY_PAGE_DOWN);
        m.put("PAGE_DOWN", GLFW.GLFW_KEY_PAGE_DOWN);
        m.put("UP", GLFW.GLFW_KEY_UP);
        m.put("DOWN", GLFW.GLFW_KEY_DOWN);
        m.put("LEFT", GLFW.GLFW_KEY_LEFT);
        m.put("RIGHT", GLFW.GLFW_KEY_RIGHT);
        m.put("SHIFT", GLFW.GLFW_KEY_LEFT_SHIFT);
        m.put("LSHIFT", GLFW.GLFW_KEY_LEFT_SHIFT);
        m.put("LEFT_SHIFT", GLFW.GLFW_KEY_LEFT_SHIFT);
        m.put("RSHIFT", GLFW.GLFW_KEY_RIGHT_SHIFT);
        m.put("RIGHT_SHIFT", GLFW.GLFW_KEY_RIGHT_SHIFT);
        m.put("CTRL", GLFW.GLFW_KEY_LEFT_CONTROL);
        m.put("CONTROL", GLFW.GLFW_KEY_LEFT_CONTROL);
        m.put("LCTRL", GLFW.GLFW_KEY_LEFT_CONTROL);
        m.put("LEFT_CONTROL", GLFW.GLFW_KEY_LEFT_CONTROL);
        m.put("RCTRL", GLFW.GLFW_KEY_RIGHT_CONTROL);
        m.put("RIGHT_CONTROL", GLFW.GLFW_KEY_RIGHT_CONTROL);
        m.put("ALT", GLFW.GLFW_KEY_LEFT_ALT);
        m.put("LALT", GLFW.GLFW_KEY_LEFT_ALT);
        m.put("LEFT_ALT", GLFW.GLFW_KEY_LEFT_ALT);
        m.put("RALT", GLFW.GLFW_KEY_RIGHT_ALT);
        m.put("RIGHT_ALT", GLFW.GLFW_KEY_RIGHT_ALT);
        m.put("SLASH", GLFW.GLFW_KEY_SLASH);
        m.put("/", GLFW.GLFW_KEY_SLASH);
        m.put("BACKSLASH", GLFW.GLFW_KEY_BACKSLASH);
        m.put("MINUS", GLFW.GLFW_KEY_MINUS);
        m.put("EQUAL", GLFW.GLFW_KEY_EQUAL);
        m.put("COMMA", GLFW.GLFW_KEY_COMMA);
        m.put("PERIOD", GLFW.GLFW_KEY_PERIOD);
        m.put("SEMICOLON", GLFW.GLFW_KEY_SEMICOLON);
        m.put("APOSTROPHE", GLFW.GLFW_KEY_APOSTROPHE);
        m.put("GRAVE", GLFW.GLFW_KEY_GRAVE_ACCENT);
        m.put("LBRACKET", GLFW.GLFW_KEY_LEFT_BRACKET);
        m.put("LEFT_BRACKET", GLFW.GLFW_KEY_LEFT_BRACKET);
        m.put("RBRACKET", GLFW.GLFW_KEY_RIGHT_BRACKET);
        m.put("RIGHT_BRACKET", GLFW.GLFW_KEY_RIGHT_BRACKET);
        return Collections.unmodifiableMap(m);
    }

    /**
     * 1. take_screenshot(maxWidth=1280, includeBase64=true)
     * Captures framebuffer and optionally resizes on the Render thread, copies pixels into memory,
     * then compresses PNG, writes latest.png, and encodes Base64 on IO_EXECUTOR (no re-read from disk).
     */
    public static void takeScreenshot(
        MinecraftClient mc,
        String reqId,
        JsonObject params,
        CompletableFuture<String> future
    ) {
        int maxWidth = DEFAULT_MAX_WIDTH;
        if (params != null && params.has("maxWidth")) {
            try {
                maxWidth = params.get("maxWidth").getAsInt();
            } catch (Exception ignored) {}
        }
        maxWidth = Math.max(MIN_SCREENSHOT_WIDTH, Math.min(maxWidth, MAX_SCREENSHOT_WIDTH));

        boolean includeBase64 = true;
        if (params != null && params.has("includeBase64")) {
            try {
                includeBase64 = params.get("includeBase64").getAsBoolean();
            } catch (Exception ignored) {}
        }

        Framebuffer fb = mc.getFramebuffer();
        if (fb == null || fb.getColorAttachment() == null) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INTERNAL, "Framebuffer chưa sẵn sàng để chụp màn hình."));
            return;
        }

        final int targetMaxWidth = maxWidth;
        final boolean emitBase64 = includeBase64;
        final Path outDir = mc.runDirectory.toPath().resolve("mcpmc_screenshots");

        try {
            ScreenshotRecorder.takeScreenshot(fb, captured -> {
                if (future.isDone()) {
                    captured.close();
                    return;
                }
                NativeImage outImage = null;
                boolean ownsOut = false;
                final int origW;
                final int origH;
                final int outW;
                final int outH;
                final int[] pixels;

                try (NativeImage src = captured) {
                    origW = src.getWidth();
                    origH = src.getHeight();
                    if (origW > targetMaxWidth && origH > 0) {
                        int newW = targetMaxWidth;
                        int newH = Math.max(1, Math.round((float) origH * ((float) newW / (float) origW)));
                        outImage = new NativeImage(src.getFormat(), newW, newH, false);
                        ownsOut = true;
                        src.resizeSubRectTo(0, 0, origW, origH, outImage);
                    } else {
                        outImage = src;
                    }

                    outW = outImage.getWidth();
                    outH = outImage.getHeight();
                    pixels = new int[outW * outH];
                    for (int y = 0; y < outH; y++) {
                        int rowOffset = y * outW;
                        for (int x = 0; x < outW; x++) {
                            pixels[rowOffset + x] = outImage.getColorArgb(x, y);
                        }
                    }
                } catch (Throwable t) {
                    future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INTERNAL, "Lỗi đọc framebuffer: " + t.getMessage()));
                    return;
                } finally {
                    if (ownsOut && outImage != null) {
                        outImage.close();
                    }
                }

                // Offload PNG compression, disk write, and Base64 encoding to background thread
                IO_EXECUTOR.execute(() -> {
                    if (future.isDone()) return;
                    try {
                        BufferedImage buffered = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
                        buffered.setRGB(0, 0, outW, outH, pixels, 0, outW);

                        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(4096, outW * outH / 4));
                        if (!ImageIO.write(buffered, "png", baos)) {
                            throw new IOException("Không tìm thấy PNG writer.");
                        }
                        byte[] pngBytes = baos.toByteArray();

                        Files.createDirectories(outDir);
                        Path outPath = outDir.resolve("latest.png");
                        Files.write(outPath, pngBytes);

                        JsonObject res = new JsonObject();
                        res.addProperty("path", outPath.toAbsolutePath().toString());
                        res.addProperty("width", outW);
                        res.addProperty("height", outH);
                        res.addProperty("originalWidth", origW);
                        res.addProperty("originalHeight", origH);
                        res.addProperty("sizeBytes", pngBytes.length);
                        if (emitBase64) {
                            res.addProperty("base64", Base64.getEncoder().encodeToString(pngBytes));
                        }
                        future.complete(McpProtocol.success(reqId, res));
                    } catch (Throwable t) {
                        future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INTERNAL, "Lỗi xuất ảnh PNG: " + t.getMessage()));
                    }
                });
            });
        } catch (Throwable t) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INTERNAL, "Không thể chụp framebuffer: " + t.getMessage()));
        }
    }

    /**
     * 2. get_logs(source="latest"|"autobuild"|"launcher"|"crash", lines=120, filter="")
     * Runs entirely on IO_EXECUTOR (off the Render thread) with regex length and time bounds.
     */
    public static void getLogsAsync(
        Path runDir,
        String reqId,
        JsonObject params,
        CompletableFuture<String> future
    ) {
        IO_EXECUTOR.execute(() -> {
            if (future.isDone()) return;
            try {
                JsonObject result = readLogsInternal(runDir, params);
                future.complete(McpProtocol.success(reqId, result));
            } catch (McpException me) {
                future.complete(McpProtocol.error(reqId, me.getCode(), me.getMessage()));
            } catch (Throwable t) {
                future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INTERNAL, "Không thể đọc file log: " + t.getMessage()));
            }
        });
    }

    private static JsonObject readLogsInternal(Path runDir, JsonObject params) {
        if (runDir == null) {
            throw new McpException(McpProtocol.ERR_INTERNAL, "runDirectory không khả dụng.");
        }

        String source = "latest";
        if (params != null && params.has("source") && !params.get("source").isJsonNull()) {
            source = params.get("source").getAsString().trim().toLowerCase(Locale.ROOT);
        }

        int maxLines = DEFAULT_LOG_LINES;
        if (params != null && params.has("lines")) {
            try {
                maxLines = params.get("lines").getAsInt();
            } catch (Exception ignored) {}
        }
        maxLines = Math.max(1, Math.min(maxLines, MAX_LOG_LINES));

        String filterStr = "";
        if (params != null && params.has("filter") && !params.get("filter").isJsonNull()) {
            filterStr = params.get("filter").getAsString();
        }
        if (filterStr.length() > MAX_REGEX_LENGTH) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                "Regex filter quá dài (tối đa " + MAX_REGEX_LENGTH + " ký tự).");
        }
        Pattern filterPattern = null;
        if (!filterStr.isEmpty()) {
            try {
                filterPattern = Pattern.compile(filterStr);
            } catch (PatternSyntaxException e) {
                throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Regex filter không hợp lệ: " + e.getMessage());
            }
        }

        Path logPath = resolveLogPath(runDir, source);

        try {
            String tail = readTailUtf8(logPath, MAX_LOG_TAIL_BYTES);
            String[] rawLines = tail.split("\\r?\\n");
            Deque<String> kept = new ArrayDeque<>(maxLines);
            int skippedSpam = 0;
            boolean timedOut = false;
            long startNanos = System.nanoTime();

            for (String line : rawLines) {
                if (isLogSpam(line)) {
                    skippedSpam++;
                    continue;
                }
                if (filterPattern != null) {
                    if (System.nanoTime() - startNanos > MAX_LOG_REGEX_NANOS) {
                        timedOut = true;
                        break;
                    }
                    if (!filterPattern.matcher(line).find()) {
                        continue;
                    }
                }
                if (kept.size() >= maxLines) {
                    kept.pollFirst();
                }
                kept.addLast(line);
            }

            JsonObject res = new JsonObject();
            res.addProperty("source", source);
            res.addProperty("path", logPath.toAbsolutePath().toString());
            res.addProperty("lineCount", kept.size());
            res.addProperty("skippedSpam", skippedSpam);
            if (timedOut) {
                res.addProperty("filterTimedOut", true);
            }
            res.addProperty("content", String.join("\n", kept));
            return res;
        } catch (IOException e) {
            throw new McpException(McpProtocol.ERR_INTERNAL, "Không thể đọc file log: " + e.getMessage());
        }
    }

    private static Path resolveLogPath(Path runDir, String source) {
        return switch (source) {
            case "latest" -> {
                Path p = runDir.resolve("logs").resolve("latest.log");
                if (!Files.isRegularFile(p)) {
                    throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Không tìm thấy file log: " + p.toAbsolutePath());
                }
                yield p;
            }
            case "launcher" -> {
                Path p = runDir.resolve("logs").resolve("launcher_log.txt");
                if (!Files.isRegularFile(p)) {
                    throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Không tìm thấy launcher log: " + p.toAbsolutePath());
                }
                yield p;
            }
            case "crash" -> {
                Path crashDir = runDir.resolve("crash-reports");
                if (!Files.isDirectory(crashDir)) {
                    throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Không tìm thấy thư mục crash-reports: " + crashDir.toAbsolutePath());
                }
                try (Stream<Path> stream = Files.list(crashDir)) {
                    yield stream
                        .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".txt"))
                        .max(Comparator.comparingLong(McpDebugService::safeLastModifiedMillis))
                        .orElseThrow(() -> new McpException(McpProtocol.ERR_INVALID_PARAMS,
                            "Không có file crash report (.txt) nào trong: " + crashDir.toAbsolutePath()));
                } catch (IOException e) {
                    throw new McpException(McpProtocol.ERR_INTERNAL, "Lỗi quét thư mục crash-reports: " + e.getMessage());
                }
            }
            case "autobuild" -> {
                List<Path> candidates = List.of(
                    runDir.resolve("autobuildfarm-debug.log"),
                    runDir.resolve("logs").resolve("autobuild-debug.log"),
                    runDir.resolve("logs").resolve("autobuildfarm-debug.log"),
                    runDir.resolve("autobuild-debug.log")
                );
                Path found = candidates.stream().filter(Files::isRegularFile).findFirst().orElse(null);
                if (found == null) {
                    throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                        "Không tìm thấy log autobuild trong: " + candidates);
                }
                yield found;
            }
            default -> throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                "Tham số 'source' không hợp lệ: '" + source + "'. Hỗ trợ: 'latest', 'autobuild', 'launcher', 'crash'.");
        };
    }

    private static long safeLastModifiedMillis(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static boolean isLogSpam(String line) {
        if (line == null) return true;
        return line.contains("GL_INVALID_ENUM") || line.contains("OpenGL debug message");
    }

    private static String readTailUtf8(Path path, long maxBytes) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            long len = raf.length();
            if (len == 0) return "";
            long start = Math.max(0L, len - maxBytes);
            raf.seek(start);
            int toRead = (int) (len - start);
            byte[] buf = new byte[toRead];
            raf.readFully(buf);
            String text = new String(buf, StandardCharsets.UTF_8);
            if (start > 0) {
                int nl = text.indexOf('\n');
                if (nl >= 0 && nl + 1 < text.length()) {
                    text = text.substring(nl + 1);
                }
            }
            return text;
        }
    }

    /**
     * 3a. get_gui_state()
     * Lists vanilla ClickableWidgets; custom-drawn GUIs using their own HitboxRegistry return widgets: [].
     */
    public static JsonObject getGuiState(MinecraftClient mc) {
        Window window = mc.getWindow();
        JsonObject res = new JsonObject();

        res.addProperty("width", window != null ? window.getWidth() : 0);
        res.addProperty("height", window != null ? window.getHeight() : 0);
        res.addProperty("scaledWidth", window != null ? window.getScaledWidth() : 0);
        res.addProperty("scaledHeight", window != null ? window.getScaledHeight() : 0);
        res.addProperty("scaleFactor", window != null ? window.getScaleFactor() : 1);

        Screen screen = mc.currentScreen;
        if (screen == null) {
            res.addProperty("screenOpen", false);
            res.addProperty("screenClass", "NONE");
            res.addProperty("title", "");
            res.add("widgets", new JsonArray());
            return res;
        }

        res.addProperty("screenOpen", true);
        res.addProperty("screenClass", screen.getClass().getSimpleName());
        res.addProperty("title", screen.getTitle() != null ? McpProtocol.stripColor(screen.getTitle().getString()) : "");

        JsonArray widgets = new JsonArray();
        Set<Element> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        collectWidgets(screen, widgets, visited);
        res.add("widgets", widgets);
        return res;
    }

    private static void collectWidgets(ParentElement parent, JsonArray out, Set<Element> visited) {
        List<? extends Element> children;
        try {
            children = parent.children();
        } catch (Throwable t) {
            return;
        }
        if (children == null) return;

        for (Element child : children) {
            if (child == null || !visited.add(child)) continue;

            if (child instanceof ClickableWidget cw && cw.visible) {
                JsonObject w = new JsonObject();
                w.addProperty("x", cw.getX());
                w.addProperty("y", cw.getY());
                w.addProperty("w", cw.getWidth());
                w.addProperty("h", cw.getHeight());
                String label = cw.getMessage() != null ? McpProtocol.stripColor(cw.getMessage().getString()) : "";
                w.addProperty("label", label);
                w.addProperty("active", cw.active);
                w.addProperty("type", cw.getClass().getSimpleName());
                if (cw instanceof TextFieldWidget tf) {
                    String text = tf.getText();
                    if (text != null && !text.isEmpty()) {
                        w.addProperty("text", text);
                    }
                }
                if (cw.isFocused()) {
                    w.addProperty("focused", true);
                }
                out.add(w);
            }

            if (child instanceof ParentElement nested) {
                collectWidgets(nested, out, visited);
            }
        }
    }

    /**
     * 3b. click_gui(x, y, button=0)
     */
    public static JsonObject clickGui(MinecraftClient mc, JsonObject params) {
        Screen screen = mc.currentScreen;
        if (screen == null) {
            throw new McpException(McpProtocol.ERR_NO_OPEN_SCREEN, "Hiện tại không có màn hình GUI nào đang mở.");
        }
        if (params == null || !params.has("x") || !params.has("y")) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Thiếu tham số 'x' hoặc 'y'.");
        }

        double scaledX, scaledY;
        try {
            scaledX = params.get("x").getAsDouble();
            scaledY = params.get("y").getAsDouble();
        } catch (Exception e) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tham số 'x' và 'y' phải là số.");
        }
        if (!Double.isFinite(scaledX) || !Double.isFinite(scaledY)) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tọa độ 'x', 'y' không hợp lệ.");
        }

        int button = 0;
        if (params.has("button")) {
            try {
                button = params.get("button").getAsInt();
            } catch (Exception e) {
                throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tham số 'button' phải là số nguyên.");
            }
        }
        if (button < 0 || button > 2) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tham số 'button' chỉ hỗ trợ 0 (trái), 1 (phải), 2 (giữa).");
        }

        Window window = mc.getWindow();
        double rawX = scaledX * window.getWidth() / (double) Math.max(1, window.getScaledWidth());
        double rawY = scaledY * window.getHeight() / (double) Math.max(1, window.getScaledHeight());
        long handle = window.getHandle();

        MouseInvoker mouseInvoker = (MouseInvoker) mc.mouse;
        MouseInput mouseInput = new MouseInput(button, 0);
        mouseInvoker.mcpmc$onCursorPos(handle, rawX, rawY);
        mouseInvoker.mcpmc$onMouseButton(handle, mouseInput, GLFW.GLFW_PRESS);
        mouseInvoker.mcpmc$onMouseButton(handle, mouseInput, GLFW.GLFW_RELEASE);

        JsonObject res = new JsonObject();
        res.addProperty("clicked", true);
        res.addProperty("screenClass", screen.getClass().getSimpleName());
        res.addProperty("afterScreenClass", mc.currentScreen != null ? mc.currentScreen.getClass().getSimpleName() : "NONE");
        res.addProperty("x", scaledX);
        res.addProperty("y", scaledY);
        res.addProperty("button", button);
        return res;
    }

    /**
     * scroll_gui(x, y, verticalAmount, horizontalAmount=0)
     */
    public static JsonObject scrollGui(MinecraftClient mc, JsonObject params) {
        Screen screen = mc.currentScreen;
        if (screen == null) {
            throw new McpException(McpProtocol.ERR_NO_OPEN_SCREEN, "Hiện tại không có màn hình GUI nào đang mở.");
        }
        if (params == null || !params.has("x") || !params.has("y") || !params.has("verticalAmount")) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Thiếu tham số 'x', 'y' hoặc 'verticalAmount'.");
        }

        double scaledX, scaledY, verticalAmount, horizontalAmount = 0.0;
        try {
            scaledX = params.get("x").getAsDouble();
            scaledY = params.get("y").getAsDouble();
            verticalAmount = params.get("verticalAmount").getAsDouble();
            if (params.has("horizontalAmount")) {
                horizontalAmount = params.get("horizontalAmount").getAsDouble();
            }
        } catch (Exception e) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tham số cuộn GUI phải là số.");
        }
        if (!Double.isFinite(scaledX) || !Double.isFinite(scaledY)
            || !Double.isFinite(verticalAmount) || !Double.isFinite(horizontalAmount)) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Giá trị tọa độ/cuộn không hợp lệ.");
        }

        Window window = mc.getWindow();
        double rawX = scaledX * window.getWidth() / (double) Math.max(1, window.getScaledWidth());
        double rawY = scaledY * window.getHeight() / (double) Math.max(1, window.getScaledHeight());
        long handle = window.getHandle();

        MouseInvoker mouseInvoker = (MouseInvoker) mc.mouse;
        mouseInvoker.mcpmc$onCursorPos(handle, rawX, rawY);
        mouseInvoker.mcpmc$onMouseScroll(handle, horizontalAmount, verticalAmount);

        JsonObject res = new JsonObject();
        res.addProperty("scrolled", true);
        res.addProperty("screenClass", screen.getClass().getSimpleName());
        res.addProperty("x", scaledX);
        res.addProperty("y", scaledY);
        res.addProperty("verticalAmount", verticalAmount);
        res.addProperty("horizontalAmount", horizontalAmount);
        return res;
    }

    /**
     * type_text(text)
     * Dispatches Unicode characters to the focused widget on the open Screen via Keyboard.onChar.
     */
    public static JsonObject typeText(MinecraftClient mc, JsonObject params) {
        Screen screen = mc.currentScreen;
        if (screen == null) {
            throw new McpException(McpProtocol.ERR_NO_OPEN_SCREEN, "Hiện tại không có màn hình GUI nào đang mở.");
        }
        if (params == null || !params.has("text") || params.get("text").isJsonNull()) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Thiếu tham số 'text'.");
        }

        String text = params.get("text").getAsString();
        if (text.isEmpty() || text.length() > MAX_TYPE_TEXT_LENGTH) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                "Độ dài 'text' phải từ 1 đến " + MAX_TYPE_TEXT_LENGTH + " ký tự.");
        }

        long handle = mc.getWindow().getHandle();
        KeyboardInvoker keyboardInvoker = (KeyboardInvoker) mc.keyboard;
        int sent = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            keyboardInvoker.mcpmc$onChar(handle, new CharInput(cp, 0));
            sent++;
        }

        JsonObject res = new JsonObject();
        res.addProperty("typed", true);
        res.addProperty("length", sent);
        res.addProperty("screenClass", screen.getClass().getSimpleName());
        return res;
    }

    /**
     * 3c. press_key(key, modifiers=[], holdTicks=0)
     * Supports immediate tap (holdTicks=0) or tick-timed hold (holdTicks 1..40) via Keyboard.onKey.
     */
    public static void pressKey(
        MinecraftClient mc,
        WebSocket conn,
        String reqId,
        JsonObject params,
        CompletableFuture<String> future
    ) {
        if (params == null || !params.has("key") || params.get("key").isJsonNull()) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS, "Thiếu tham số 'key'."));
            return;
        }

        String rawKey = params.get("key").getAsString().trim();
        if (rawKey.isEmpty()) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS, "Tên phím 'key' không được để trống."));
            return;
        }

        String normKey = rawKey.toUpperCase(Locale.ROOT);
        Integer keyCode = KEY_MAP.get(normKey);
        if (keyCode == null) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS, "Tên phím không được hỗ trợ: '" + rawKey + "'."));
            return;
        }

        int modifiers = parseModifiers(params);

        int holdTicks = 0;
        if (params.has("holdTicks")) {
            try {
                holdTicks = params.get("holdTicks").getAsInt();
            } catch (Exception e) {
                future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS, "Tham số 'holdTicks' phải là số nguyên."));
                return;
            }
        }
        if (holdTicks < 0 || holdTicks > MAX_HOLD_TICKS) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INVALID_PARAMS,
                "Tham số 'holdTicks' phải trong khoảng 0.." + MAX_HOLD_TICKS + "."));
            return;
        }

        int scancode = 0;
        try {
            int sc = GLFW.glfwGetKeyScancode(keyCode);
            if (sc > 0) scancode = sc;
        } catch (Throwable ignored) {}

        long handle = mc.getWindow().getHandle();
        KeyInput keyInput = new KeyInput(keyCode, scancode, modifiers);
        KeyboardInvoker keyboardInvoker = (KeyboardInvoker) mc.keyboard;

        keyboardInvoker.mcpmc$onKey(handle, GLFW.GLFW_PRESS, keyInput);

        if (holdTicks == 0) {
            keyboardInvoker.mcpmc$onKey(handle, GLFW.GLFW_RELEASE, keyInput);
            JsonObject res = new JsonObject();
            res.addProperty("pressed", true);
            res.addProperty("key", normKey);
            res.addProperty("keyCode", keyCode);
            res.addProperty("modifiers", modifiers);
            res.addProperty("holdTicks", 0);
            res.addProperty("screenClass", mc.currentScreen != null ? mc.currentScreen.getClass().getSimpleName() : "NONE");
            future.complete(McpProtocol.success(reqId, res));
        } else {
            McpTickController.startKeyHold(mc, conn, reqId, normKey, keyCode, modifiers, holdTicks, keyInput, future);
        }
    }

    private static int parseModifiers(JsonObject params) {
        if (params == null || !params.has("modifiers") || params.get("modifiers").isJsonNull()) {
            return 0;
        }
        int mask = 0;
        JsonElement el = params.get("modifiers");
        if (el.isJsonArray()) {
            for (JsonElement item : el.getAsJsonArray()) {
                if (item.isJsonNull()) continue;
                String name = item.getAsString().trim().toLowerCase(Locale.ROOT);
                switch (name) {
                    case "shift" -> mask |= GLFW.GLFW_MOD_SHIFT;
                    case "ctrl", "control" -> mask |= GLFW.GLFW_MOD_CONTROL;
                    case "alt" -> mask |= GLFW.GLFW_MOD_ALT;
                    default -> throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                        "Modifier không hợp lệ: '" + name + "'. Hỗ trợ: 'shift', 'ctrl', 'alt'.");
                }
            }
        } else if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("shift") && obj.get("shift").getAsBoolean()) mask |= GLFW.GLFW_MOD_SHIFT;
            if (obj.has("ctrl") && obj.get("ctrl").getAsBoolean()) mask |= GLFW.GLFW_MOD_CONTROL;
            if (obj.has("control") && obj.get("control").getAsBoolean()) mask |= GLFW.GLFW_MOD_CONTROL;
            if (obj.has("alt") && obj.get("alt").getAsBoolean()) mask |= GLFW.GLFW_MOD_ALT;
        }
        return mask;
    }

    /**
     * 4. get_region_blocks(x1, y1, z1, x2, y2, z2, filter="", maxBlocks=512)
     * Scans up to 16x16x16, omits minecraft: prefix for compact JSON, supports regex filter & maxBlocks cap.
     */
    public static JsonObject getRegionBlocks(MinecraftClient mc, JsonObject params) {
        if (mc.player == null || mc.world == null) {
            throw new McpException(McpProtocol.ERR_NOT_IN_WORLD, "Người chơi chưa tham gia thế giới.");
        }
        if (params == null || !params.has("x1") || !params.has("y1") || !params.has("z1")
            || !params.has("x2") || !params.has("y2") || !params.has("z2")) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Thiếu tọa độ 'x1, y1, z1, x2, y2, z2'.");
        }

        int x1, y1, z1, x2, y2, z2;
        try {
            x1 = params.get("x1").getAsInt();
            y1 = params.get("y1").getAsInt();
            z1 = params.get("z1").getAsInt();
            x2 = params.get("x2").getAsInt();
            y2 = params.get("y2").getAsInt();
            z2 = params.get("z2").getAsInt();
        } catch (Exception e) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tọa độ vùng phải là số nguyên.");
        }

        int maxBlocks = DEFAULT_MAX_BLOCKS;
        if (params.has("maxBlocks")) {
            try {
                maxBlocks = params.get("maxBlocks").getAsInt();
            } catch (Exception e) {
                throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tham số 'maxBlocks' phải là số nguyên.");
            }
        }
        maxBlocks = Math.max(1, Math.min(maxBlocks, MAX_REGION_BLOCKS));

        String filterStr = "";
        if (params.has("filter") && !params.get("filter").isJsonNull()) {
            filterStr = params.get("filter").getAsString().trim();
        }
        if (filterStr.length() > MAX_REGEX_LENGTH) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                "Filter quá dài (tối đa " + MAX_REGEX_LENGTH + " ký tự).");
        }
        Pattern filterPattern = null;
        if (!filterStr.isEmpty()) {
            try {
                filterPattern = Pattern.compile(filterStr, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Regex filter không hợp lệ: " + e.getMessage());
            }
        }

        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
        int minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
        int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);

        int sizeX = maxX - minX + 1;
        int sizeY = maxY - minY + 1;
        int sizeZ = maxZ - minZ + 1;

        if (sizeX > MAX_REGION_AXIS || sizeY > MAX_REGION_AXIS || sizeZ > MAX_REGION_AXIS) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                "Kích thước vùng (" + sizeX + "x" + sizeY + "x" + sizeZ + ") vượt quá giới hạn 16x16x16.");
        }

        JsonArray blocks = new JsonArray();
        int unloaded = 0;
        boolean truncated = false;
        BlockPos.Mutable mutable = new BlockPos.Mutable();

        outer:
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    mutable.set(x, y, z);
                    if (!mc.world.isChunkLoaded(x >> 4, z >> 4)) {
                        unloaded++;
                        continue;
                    }
                    BlockState state = mc.world.getBlockState(mutable);
                    if (state.isAir()) continue;

                    String fullId = Registries.BLOCK.getId(state.getBlock()).toString();
                    String shortId = fullId.startsWith("minecraft:") ? fullId.substring("minecraft:".length()) : fullId;

                    if (filterPattern != null
                        && !filterPattern.matcher(shortId).find()
                        && !filterPattern.matcher(fullId).find()) {
                        continue;
                    }

                    if (blocks.size() >= maxBlocks) {
                        truncated = true;
                        break outer;
                    }

                    JsonObject b = new JsonObject();
                    b.addProperty("x", x);
                    b.addProperty("y", y);
                    b.addProperty("z", z);
                    b.addProperty("id", shortId);

                    JsonObject props = new JsonObject();
                    for (Property<?> prop : state.getProperties()) {
                        String name = prop.getName();
                        if (REGION_PROPS.contains(name)) {
                            Comparable<?> val = state.get(prop);
                            if (val != null) {
                                String outName = "level".equals(name) ? "fluidLevel" : name;
                                props.addProperty(outName, val.toString());
                            }
                        }
                    }
                    if (!props.has("fluidLevel")) {
                        FluidState fs = state.getFluidState();
                        if (fs != null && !fs.isEmpty()) {
                            props.addProperty("fluidLevel", fs.getLevel());
                        }
                    }
                    if (!props.isEmpty()) {
                        b.add("props", props);
                    }
                    blocks.add(b);
                }
            }
        }

        JsonObject res = new JsonObject();
        res.add("min", intTriple(minX, minY, minZ));
        res.add("max", intTriple(maxX, maxY, maxZ));
        res.add("size", intTriple(sizeX, sizeY, sizeZ));
        res.addProperty("count", blocks.size());
        if (truncated) {
            res.addProperty("truncated", true);
        }
        if (unloaded > 0) {
            res.addProperty("unloaded", unloaded);
        }
        res.add("blocks", blocks);
        return res;
    }

    private static JsonArray intTriple(int a, int b, int c) {
        JsonArray arr = new JsonArray();
        arr.add(a);
        arr.add(b);
        arr.add(c);
        return arr;
    }
}
