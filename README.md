# Pedalboard — giả lập effect guitar điện

Chạy hoàn toàn trong trình duyệt bằng Web Audio API, không cần cài gì.

## Mở app

- Cách nhanh: nhấp đúp `index.html` để mở bằng Chrome hoặc Edge.
- Hoặc chạy server cục bộ trong thư mục này rồi mở http://localhost:5180:

```powershell
python -m http.server 5180 --bind 127.0.0.1
```

Lần đầu chọn **Guitar**, trình duyệt sẽ hỏi quyền dùng micro: hãy cho phép (sound card được tính là micro).

## Cắm guitar

Guitar → sound card (cổng Hi-Z / Instrument) → USB. Trong app chọn đúng thiết bị và kênh (guitar thường ở kênh 1).
Đeo tai nghe có dây cắm vào sound card. Tai nghe Bluetooth trễ quá nhiều để chơi.

## Có gì

- 14 pedal theo thứ tự kéo-thả được: Gate, Comp, Wah, Overdrive, Distortion/Fuzz, Amp (Clean/Crunch/Lead), Cab (1x12/2x12/4x12), Mèo (gảy là kêu meo meo), EQ 5 băng, Phaser, Chorus, Tremolo, Delay (mono/ping-pong), Reverb (Room/Hall/Plate).
- 33 preset có sẵn chia theo nhóm (Clean, Crunch & rock, Lead, High gain, Không gian, Fuzz & cổ điển, Tiếng mèo), lưu preset riêng (trong trình duyệt), tự nhớ thiết lập lần trước.
- Tuner chromatic, đồng hồ mức vào/ra.
- Ghi âm (nút Ghi âm hoặc phím R): ghi đúng tiếng đã qua effect ra file WAV stereo, kèm tuỳ chọn ghi tín hiệu gốc (DI). Mỗi bản ghi nghe lại, tải WAV, tải DI, xoá được; nút "Phát DI qua pedal" phát lặp phần DI qua pedalboard để thử preset khác rồi ghi lại (re-amp). Bản ghi chỉ nằm trong bộ nhớ đến khi đóng trang.
- Nguồn thử: riff mẫu tổng hợp bằng code, hoặc file âm thanh (nên dùng bản thu DI chưa qua effect).

## Dùng trong REAPER

Thư mục `reaper/` có bản plugin CLAP và JSFX với đủ pedal và preset. Dùng được với mọi sound card (audio interface) có cổng cắm guitar.

**Tải plugin dựng sẵn ở trang [Releases](https://github.com/giahungnguyen10326-a11y/pedalboard/releases/latest)**: `Pedalboard.clap` (Windows 64-bit) và `Pedalboard.jsfx`. Cách cài và thiết lập sound card xem [`reaper/README.md`](reaper/README.md).

## Cấu trúc

- `index.html`, `css/style.css` — giao diện.
- `js/effects.js` — các pedal (đồ thị Web Audio của từng effect).
- `js/engine.js` — nguồn vào, chuỗi pedal, đầu ra, đo mức, ghi âm.
- `js/app.js` — núm xoay, footswitch, preset, tuner.
- `js/presets.js`, `js/riff.js` — preset có sẵn; riff mẫu và bộ dò cao độ cho tuner.
- `js/worklets.js` — bản cũ dùng AudioWorklet, không còn được nạp; có thể xoá.

## Giấy phép

MIT — xem file [LICENSE](LICENSE). Thư viện CLAP trong `reaper/clap/third_party/clap` thuộc dự án free-audio/clap, cũng theo giấy phép MIT.
