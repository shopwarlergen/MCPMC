package com.mcpmc;

import com.google.gson.JsonArray;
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
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.input.MouseInput;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.client.util.Window;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Debug, observation, GUI automation, and region inspection tools for AI agents.
 * All Minecraft world, framebuffer, GUI, and input operations run strictly on the Render thread.
 */
public class McpDebugService {
    private static final int MAX_REGION_AXIS = 16;
    private static final int DEFAULT_MAX_WIDTH = 1280;
    private static final int MIN_SCREENSHOT_WIDTH = 64;
    private static final int MAX_SCREENSHOT_WIDTH = 3840;
    private static final int DEFAULT_LOG_LINES = 120;
    private static final int MAX_LOG_LINES = 500;
    private static final long MAX_LOG_TAIL_BYTES = 1024L * 1024L; // Read at most 1MB from EOF

    private static final Set<String> REGION_PROPS = Set.of(
        "facing", "waterlogged", "delay", "mode", "half", "level"
    );

    private static final Map<String, Integer> KEY_MAP = buildKeyMap();

    private static Map<String, Integer> buildKeyMap() {
        Map<String, Integer> m = new HashMap<>();
        // Letters A-Z
        for (char c = 'A'; c <= 'Z'; c++) {
            m.put(String.valueOf(c), GLFW.GLFW_KEY_A + (c - 'A'));
        }
        // Digits 0-9
        for (char c = '0'; c <= '9'; c++) {
            m.put(String.valueOf(c), GLFW.GLFW_KEY_0 + (c - '0'));
        }
        // Function keys F1-F12
        for (int i = 1; i <= 12; i++) {
            m.put("F" + i, GLFW.GLFW_KEY_F1 + (i - 1));
        }
        // Navigation & control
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
        // Modifiers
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
        // Punctuation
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
     * 1. take_screenshot(maxWidth=1280, includeBase64=false)
     * Captures the current Minecraft framebuffer on the Render thread, optionally resizes,
     * saves to <runDir>/mcpmc_screenshots/latest.png, and optionally includes PNG base64.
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

        boolean includeBase64 = false;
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

        try {
            ScreenshotRecorder.takeScreenshot(fb, captured -> {
                if (future.isDone()) {
                    captured.close();
                    return;
                }
                NativeImage outImage = null;
                boolean ownsOut = false;
                try (NativeImage src = captured) {
                    int origW = src.getWidth();
                    int origH = src.getHeight();
                    if (origW > targetMaxWidth && origH > 0) {
                        int newW = targetMaxWidth;
                        int newH = Math.max(1, Math.round((float) origH * ((float) newW / (float) origW)));
                        outImage = new NativeImage(src.getFormat(), newW, newH, false);
                        ownsOut = true;
                        src.resizeSubRectTo(0, 0, origW, origH, outImage);
                    } else {
                        outImage = src;
                    }

                    Path outDir = mc.runDirectory.toPath().resolve("mcpmc_screenshots");
                    Files.createDirectories(outDir);
                    Path outPath = outDir.resolve("latest.png");
                    outImage.writeTo(outPath);

                    byte[] pngBytes = Files.readAllBytes(outPath);

                    JsonObject res = new JsonObject();
                    res.addProperty("path", outPath.toAbsolutePath().toString());
                    res.addProperty("width", outImage.getWidth());
                    res.addProperty("height", outImage.getHeight());
                    res.addProperty("originalWidth", origW);
                    res.addProperty("originalHeight", origH);
                    res.addProperty("sizeBytes", pngBytes.length);
                    if (emitBase64) {
                        res.addProperty("base64", Base64.getEncoder().encodeToString(pngBytes));
                    }
                    future.complete(McpProtocol.success(reqId, res));
                } catch (Throwable t) {
                    future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INTERNAL, "Lỗi xuất ảnh PNG: " + t.getMessage()));
                } finally {
                    if (ownsOut && outImage != null) {
                        outImage.close();
                    }
                }
            });
        } catch (Throwable t) {
            future.complete(McpProtocol.error(reqId, McpProtocol.ERR_INTERNAL, "Không thể chụp framebuffer: " + t.getMessage()));
        }
    }

    /**
     * 2. get_logs(source="latest"|"autobuild", lines=120, filter="")
     * Reads log tail from game dir, strips GL_INVALID_ENUM / OpenGL debug message spam,
     * and optionally filters lines with a regex.
     */
    public static JsonObject getLogs(MinecraftClient mc, JsonObject params) {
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
        Pattern filterPattern = null;
        if (!filterStr.isEmpty()) {
            try {
                filterPattern = Pattern.compile(filterStr);
            } catch (PatternSyntaxException e) {
                throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Regex filter không hợp lệ: " + e.getMessage());
            }
        }

        Path runDir = mc.runDirectory.toPath();
        Path logPath;
        if ("latest".equals(source)) {
            logPath = runDir.resolve("logs").resolve("latest.log");
            if (!Files.isRegularFile(logPath)) {
                throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Không tìm thấy file log: " + logPath.toAbsolutePath());
            }
        } else if ("autobuild".equals(source)) {
            List<Path> candidates = List.of(
                runDir.resolve("autobuildfarm-debug.log"),
                runDir.resolve("logs").resolve("autobuild-debug.log"),
                runDir.resolve("logs").resolve("autobuildfarm-debug.log"),
                runDir.resolve("autobuild-debug.log")
            );
            logPath = candidates.stream().filter(Files::isRegularFile).findFirst().orElse(null);
            if (logPath == null) {
                throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                    "Không tìm thấy log autobuild trong: " + candidates);
            }
        } else {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS,
                "Tham số 'source' không hợp lệ: '" + source + "'. Hỗ trợ: 'latest', 'autobuild'.");
        }

        try {
            String tail = readTailUtf8(logPath, MAX_LOG_TAIL_BYTES);
            String[] rawLines = tail.split("\\r?\\n");
            Deque<String> kept = new ArrayDeque<>(maxLines);
            int skippedSpam = 0;

            for (String line : rawLines) {
                if (isLogSpam(line)) {
                    skippedSpam++;
                    continue;
                }
                if (filterPattern != null && !filterPattern.matcher(line).find()) {
                    continue;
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
            res.addProperty("content", String.join("\n", kept));
            return res;
        } catch (IOException e) {
            throw new McpException(McpProtocol.ERR_INTERNAL, "Không thể đọc file log: " + e.getMessage());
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
            // If we started mid-file, drop the first potentially truncated line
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
     * Returns current Screen info, window/scaled dimensions, and clickable widgets.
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
     * Sends cursor move + mouse press/release in scaled GUI coordinates on the Render thread.
     */
    public static JsonObject clickGui(MinecraftClient mc, JsonObject params) {
        Screen screen = mc.currentScreen;
        if (screen == null) {
            throw new McpException(McpProtocol.ERR_NO_OPEN_SCREEN, "Hiện tại không có màn hình GUI nào đang mở.");
        }
        if (params == null || !params.has("x") || !params.has("y")) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Thiếu tham số 'x' hoặc 'y'.");
        }

        double scaledX;
        double scaledY;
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
        int scaledW = Math.max(1, window.getScaledWidth());
        int scaledH = Math.max(1, window.getScaledHeight());
        double rawX = scaledX * window.getWidth() / (double) scaledW;
        double rawY = scaledY * window.getHeight() / (double) scaledH;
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
     * 3c. press_key(key)
     * Presses and releases a named key via Minecraft's native Keyboard.onKey pipeline.
     */
    public static JsonObject pressKey(MinecraftClient mc, JsonObject params) {
        if (params == null || !params.has("key") || params.get("key").isJsonNull()) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Thiếu tham số 'key'.");
        }

        String rawKey = params.get("key").getAsString().trim();
        if (rawKey.isEmpty()) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tên phím 'key' không được để trống.");
        }

        String normKey = rawKey.toUpperCase(Locale.ROOT);
        Integer keyCode = KEY_MAP.get(normKey);
        if (keyCode == null) {
            throw new McpException(McpProtocol.ERR_INVALID_PARAMS, "Tên phím không được hỗ trợ: '" + rawKey + "'.");
        }

        int scancode = 0;
        try {
            int sc = GLFW.glfwGetKeyScancode(keyCode);
            if (sc > 0) scancode = sc;
        } catch (Throwable ignored) {}

        long handle = mc.getWindow().getHandle();
        KeyInput keyInput = new KeyInput(keyCode, scancode, 0);
        KeyboardInvoker keyboardInvoker = (KeyboardInvoker) mc.keyboard;
        keyboardInvoker.mcpmc$onKey(handle, GLFW.GLFW_PRESS, keyInput);
        keyboardInvoker.mcpmc$onKey(handle, GLFW.GLFW_RELEASE, keyInput);

        JsonObject res = new JsonObject();
        res.addProperty("pressed", true);
        res.addProperty("key", normKey);
        res.addProperty("keyCode", keyCode);
        res.addProperty("screenClass", mc.currentScreen != null ? mc.currentScreen.getClass().getSimpleName() : "NONE");
        return res;
    }

    /**
     * 4. get_region_blocks(x1, y1, z1, x2, y2, z2)
     * Scans a region up to 16x16x16 and returns compact JSON of non-air blocks with key properties.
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
        BlockPos.Mutable mutable = new BlockPos.Mutable();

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

                    JsonObject b = new JsonObject();
                    b.addProperty("x", x);
                    b.addProperty("y", y);
                    b.addProperty("z", z);
                    b.addProperty("id", Registries.BLOCK.getId(state.getBlock()).toString());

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
                    // Fallback fluidLevel for waterlogged/fluid blocks without explicit "level" property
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
