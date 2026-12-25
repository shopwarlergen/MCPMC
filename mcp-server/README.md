# MCPMC Node.js MCP Server (Minecraft Fabric 1.21.11)

Standalone Node.js MCP Server kết nối qua `stdio` (`@modelcontextprotocol/sdk`) với Embedded WebSocket Server (`ws://127.0.0.1:8765`) bên trong mod Fabric **MCPMC**.

## Danh sách 28 Công cụ MCP

### Telemetry & Đọc thế giới
1. `mc_get_player_status`: Tọa độ, `yaw`, `pitch`, `headYaw`, hướng la bàn, máu, đói, giáp, `gameMode`, `selectedHotbarSlot`, FPS, màn hình đang mở và vật phẩm hai tay.
2. `mc_get_inventory`: Kiểm kê 41 ô hành trang (Hotbar, túi chính, giáp, tay phụ).
3. `mc_get_open_container`: Tiêu đề, `syncId` và vật phẩm trong rương / container đang mở.
4. `mc_get_nearby_entities`: Quét thực thể xung quanh (1..128 block, mặc định 48).
5. `mc_scan_block_entities`: Quét rương, thùng, shulker, hopper, lò nung, spawner (1..6 chunk).
6. `mc_get_block_context`: Chi tiết khối dưới chân, tại chân, ngang mắt hoặc `(x, y, z)`.
7. `mc_get_recent_chat`: Lấy 1..100 dòng chat gần nhất (`CHAT` / `GAME`).
8. `mc_get_region_blocks`: Quét nhanh vùng tối đa `16x16x16`, trả JSON gọn (bỏ `minecraft:`), hỗ trợ `filter` regex và `maxBlocks` (1..2048, mặc định 512).

### Hành động & Điều khiển
9. `mc_send_chat_or_command`: Gửi tin nhắn chat hoặc lệnh server (`/...`).
10. `mc_select_hotbar_slot`: Chọn ô hotbar (0..8).
11. `mc_click_container_slot`: Click (`PICKUP`, `QUICK_MOVE`, `THROW`) trong container đang mở.
12. `mc_close_current_screen`: Đóng giao diện đang mở.
13. `mc_look_at`: Xoay `yaw`, `headYaw` và `pitch` tới tọa độ `(x, y, z)`.
14. `mc_interact_block`: Chuột phải vào bề mặt `face` của khối trong tầm với 4.5 block.
15. `mc_use_item`: Sử dụng vật phẩm trên tay `MAIN` hoặc `OFF` (`interactItem`).
16. `mc_attack_block`: Đánh/đào khối trong tầm với 4.5 block (`durationTicks`: 1..200).
17. `mc_set_movement`: Giữ phím di chuyển trong `durationMs` (50..5000ms), tự nhả phím khi hết giờ, mở GUI, rời world hoặc ngắt kết nối.

### Schematic Auto-Build
18. `mc_parse_schematic`: Phân tích file `.litematic` / `.schem`.
19. `mc_print_schematic`: In bản vẽ vào thế giới từ dưới lên trên (2 lượt).
20. `mc_verify_structure`: Xác minh cấu trúc đã xây so với schematic gốc.

### Debug, Quan sát, GUI & Điều phối
21. `mc_take_screenshot`: Chụp framebuffer (`maxWidth=1280`, `includeBase64=true`), lưu `run/mcpmc_screenshots/latest.png` và trả MCP `image/png` block.
22. `mc_get_logs`: Đọc tail log trên luồng nền (`source`: `latest`, `autobuild`, `launcher`, `crash`), lọc regex, tự bỏ spam `GL_INVALID_ENUM` / `OpenGL debug message`.
23. `mc_get_gui_state`: Trả `screenClass`, `title`, kích thước cửa sổ và danh sách `ClickableWidget` vanilla (GUI tự vẽ dùng `HitboxRegistry` trả `widgets: []`).
24. `mc_click_gui`: Click chuột tại tọa độ scaled `(x, y, button=0..2)` trên GUI đang mở.
25. `mc_scroll_gui`: Cuộn chuột tại tọa độ scaled `(x, y, verticalAmount, horizontalAmount=0)`.
26. `mc_type_text`: Nhập chuỗi ký tự Unicode vào ô đang focus trên GUI (`Keyboard.onChar`).
27. `mc_press_key`: Nhấn/nhả phím theo tên, hỗ trợ `modifiers` (`shift`, `ctrl`, `alt`) và `holdTicks` (0..40 tick).
28. `mc_wait_ticks`: Chờ đúng `count` client tick (1..400), trả `{ tick, pos, chatCount, screenClass }`.

## Cài đặt & Cấu hình

```bash
cd mcp-server
npm install
node index.js
```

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
