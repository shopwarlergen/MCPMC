# 🎮 MCPMC — Cầu Nối AI Trợ Lý Cho Minecraft Fabric 1.21.11

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.11-brightgreen.svg)](https://www.minecraft.net/)
[![Fabric](https://img.shields.io/badge/Modloader-Fabric-blue.svg)](https://fabricmc.net/)
[![MCP](https://img.shields.io/badge/Protocol-Model_Context_Protocol-orange.svg)](https://modelcontextprotocol.io/)
[![Release](https://img.shields.io/github/v/release/shopwarlergen/MCPMC?color=success)](https://github.com/shopwarlergen/MCPMC/releases/latest)

**MCPMC** là cầu nối đưa các **AI Agent** hàng đầu hiện nay (như Claude Desktop, Antigravity, Cursor,...) trực tiếp vào thế giới Minecraft của bạn.

AI có thể quan sát trạng thái thời gian thực (máu, đói, túi đồ, vùng khối, ảnh chụp màn hình, log, chat) và thực thi hành động điều khiển (xoay đầu, tương tác khối/item, đào khối, di chuyển, thao tác GUI/bàn phím và tự xây schematic).

---

## 📥 TẢI VỀ NHANH (Download)

👉 **[Tải file Mod `mcpmc.jar` (v1.1.0 - Mới nhất)](https://github.com/shopwarlergen/MCPMC/releases/download/v1.1.0/mcpmc.jar)**

*(Chỉ cần tải 1 file `.jar` này là đủ để cài vào game, `Java-WebSocket` đã được đóng gói sẵn bên trong)*

---

## 🚀 HƯỚNG DẪN CÀI ĐẶT NHANH

### Bước 1: Cài đặt Mod vào Minecraft
1. Cài đặt **Minecraft 1.21.11** với **Fabric Loader** và **Fabric API**.
2. Tải **[mcpmc.jar (v1.1.0)](https://github.com/shopwarlergen/MCPMC/releases/download/v1.1.0/mcpmc.jar)** và đặt vào thư mục `mods`.
3. Khởi động game. Mod sẽ tự động lắng nghe tại `127.0.0.1:8765`.

*(Dành cho dev tự build: chạy `./gradlew build`; nếu muốn tự copy JAR sang thư mục mods của launcher, truyền `-PmodrinthModsDir="D:/path/to/mods"` hoặc biến môi trường `MODRINTH_MODS_DIR`)*

### Bước 2: Cài đặt MCP Server (Node.js)
```bash
cd mcp-server
npm install
```

### Bước 3: Kết nối với ứng dụng AI
Thêm cấu hình sau vào `claude_desktop_config.json` (hoặc cấu hình MCP stdio tương đương của Antigravity / Cursor):

```json
{
  "mcpServers": {
    "mcpmc": {
      "command": "node",
      "args": ["D:/mcpmc/mcp-server/index.js"],
      "env": {
        "MC_MCP_WS_URL": "ws://127.0.0.1:8765"
      }
    }
  }
}
```

Khởi động lại ứng dụng AI, bạn sẽ thấy đủ **28 công cụ** của `mcpmc` sẵn sàng sử dụng!

---

## 🛠 Danh sách 28 công cụ MCP

| Tên công cụ (MCP) | Nhóm | Công dụng |
| :--- | :---: | :--- |
| `mc_get_player_status` | 👁️ Mắt (Đọc) | Đọc tọa độ, `yaw`, `pitch`, `headYaw`, hướng la bàn, máu, đói, giáp, `gameMode`, `selectedHotbarSlot`, FPS, màn hình đang mở và vật phẩm trên hai tay |
| `mc_get_inventory` | 👁️ Mắt (Đọc) | Kiểm kê 41 ô hành trang (Hotbar, túi chính, giáp, tay phụ) |
| `mc_get_open_container` | 👁️ Mắt (Đọc) | Đọc tiêu đề, `syncId` và danh sách vật phẩm trong rương / container đang mở |
| `mc_get_nearby_entities` | 👁️ Mắt (Đọc) | Quét người chơi, quái vật, động vật và item rơi xung quanh (1..128 block) |
| `mc_scan_block_entities` | 👁️ Mắt (Đọc) | Quét rương, thùng, shulker, hopper, lò nung, spawner theo bán kính chunk (1..6) |
| `mc_get_block_context` | 👁️ Mắt (Đọc) | Đọc block dưới chân, tại chân, ngang mắt hoặc tọa độ `(x, y, z)` chỉ định |
| `mc_get_recent_chat` | 👁️ Mắt (Đọc) | Đọc lịch sử 1..100 dòng chat gần nhất (`CHAT` / `GAME`) |
| `mc_get_region_blocks` | 👁️ Mắt (Đọc) | Quét vùng tối đa `16x16x16`, trả JSON gọn các block khác `air` (bỏ tiền tố `minecraft:`), hỗ trợ `filter` regex, `maxBlocks` (mặc định 512, tối đa 2048) và các thuộc tính `facing`, `waterlogged`, `delay`, `mode`, `half`, `fluidLevel` |
| `mc_send_chat_or_command` | 🖐️ Tay (Hành động) | Gửi tin nhắn chat hoặc lệnh server (bắt đầu bằng `/`) |
| `mc_select_hotbar_slot` | 🖐️ Tay (Hành động) | Chọn ô hotbar từ 0 đến 8 |
| `mc_click_container_slot` | 🖐️ Tay (Hành động) | Click (`PICKUP`, `QUICK_MOVE`, `THROW`) vào slot của container đang mở |
| `mc_close_current_screen` | 🖐️ Tay (Hành động) | Đóng giao diện rương / GUI đang mở |
| `mc_look_at` | 🖐️ Tay (Hành động) | Xoay `yaw`, `headYaw` và `pitch` hướng thẳng tới tọa độ `(x, y, z)` |
| `mc_interact_block` | 🖐️ Tay (Hành động) | Tương tác chuột phải lên mặt khối (`hitPos` trên bề mặt `face`) trong tầm với 4.5 block |
| `mc_use_item` | 🖐️ Tay (Hành động) | Sử dụng item trên tay `MAIN` hoặc `OFF` (`interactItem` — đổ/múc xô nước, lava, ăn...) |
| `mc_attack_block` | 🖐️ Tay (Hành động) | Đánh/đào khối trong tầm với 4.5 block (`durationTicks`: 1..200) |
| `mc_set_movement` | 🖐️ Tay (Hành động) | Giữ các phím di chuyển trong `durationMs` (50..5000ms), tự nhả phím khi hết giờ, mở GUI, rời world hoặc ngắt kết nối |
| `mc_parse_schematic` | 🏗️ Xây dựng | Đọc và phân tích bản vẽ `.litematic` / `.schem` |
| `mc_print_schematic` | 🏗️ Xây dựng | Tự động in bản vẽ vào game từ dưới lên trên theo tầng Y (2 lượt) |
| `mc_verify_structure` | 🏗️ Xây dựng | Đối chiếu độ chính xác của công trình đã xây so với bản vẽ gốc |
| `mc_take_screenshot` | 🧪 Debug & Quan sát | Chụp framebuffer trên Render thread, nén PNG & encode Base64 ở background thread, lưu `run/mcpmc_screenshots/latest.png`, trả metadata + MCP `image/png` block (`includeBase64=true`) |
| `mc_get_logs` | 🧪 Debug & Quan sát | Đọc tail file log ở background thread: `latest`, `autobuild`, `launcher` (`logs/launcher_log.txt`), `crash` (file mới nhất trong `crash-reports/`), hỗ trợ regex `filter` và tự bỏ spam `GL_INVALID_ENUM` / `OpenGL debug message` |
| `mc_get_gui_state` | 🖥️ GUI & Input | Đọc `screenClass`, `title`, kích thước cửa sổ (`width`, `height`, `scaledWidth`, `scaledHeight`) và danh sách `ClickableWidget` vanilla |
| `mc_click_gui` | 🖥️ GUI & Input | Gửi sự kiện click chuột tại tọa độ scaled `(x, y, button=0..2)` vào GUI đang mở |
| `mc_scroll_gui` | 🖥️ GUI & Input | Gửi sự kiện cuộn chuột `(x, y, verticalAmount, horizontalAmount=0)` vào GUI đang mở |
| `mc_type_text` | 🖥️ GUI & Input | Nhập chuỗi ký tự Unicode vào ô đang focus trên GUI (`Keyboard.onChar`) |
| `mc_press_key` | 🖥️ GUI & Input | Nhấn/nhả phím theo tên, hỗ trợ `modifiers` (`shift`, `ctrl`, `alt`) và giữ phím `holdTicks` (0..40 tick) |
| `mc_wait_ticks` | ⏱️ Điều phối | Chờ đúng `count` client tick (1..400) và trả `{ tick, pos, chatCount, screenClass }` |

> **Lưu ý về `mc_get_gui_state`:** Tool này chỉ liệt kê các widget kế thừa `ClickableWidget` của vanilla Minecraft. Các GUI tự vẽ (như AutoBuilder dùng `HitboxRegistry`) sẽ trả `widgets: []` — khi đó AI chỉ cần kết hợp `mc_take_screenshot` + `mc_click_gui` + `mc_scroll_gui` để quan sát và bấm trực tiếp theo tọa độ scaled.

---

## 🔒 Bảo mật & An toàn
- **Chỉ lắng nghe loopback (`127.0.0.1:8765`):** Không mở cổng ra mạng ngoài.
- **Tách luồng an toàn:** Thao tác world/GUI/input/chụp framebuffer chạy trên Render thread (timeout 5s, riêng `mc_take_screenshot` là 8s); đọc file log, nén PNG và encode Base64 chạy trên background executor để tránh tụt FPS.

---

## 📄 Bản quyền
Dự án phát hành theo giấy phép MIT. Đóng góp tại [GitHub Repository](https://github.com/shopwarlergen/MCPMC).
