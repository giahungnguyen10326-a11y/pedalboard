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

## Đệm Trống (app Android)

Thư mục `demtrong/` là một app Android riêng: chọn điệu, trống đệm cho người hát hoặc đàn, tự dồn trống khi chuyển đoạn và tự kết bài. Chạy không cần mạng, từ Android 10 trở lên.

- **Tự bấm:** bấm Dạo đầu, Phiên khúc, Điệp khúc lúc nào cũng được; trống dồn một câu rồi sang đoạn mới đúng đầu ô nhịp. Có nút Dồn trống và Kết bài.
- **Theo bài:** xếp sẵn các đoạn và số ô nhịp, trống tự chạy từ đầu đến kết. Lưu được nhiều bài, mỗi bài nhớ điệu và tempo riêng.
- 20 điệu: Bolero, Slow rock, Ballad, Rumba, Cha cha cha, Valse, Boston, Tango, Disco, Twist, Pop, Rock, Bossa nova…
- Trống chạy tiếp khi mở app khác xem lời hoặc tắt màn hình.
- Sân khấu có dàn trống chuyển động theo đúng tiếng đang vang: dùi vung, trống nảy, chũm chọe lắc, đèn chân sân khấu là phách. Chạm vào trống nào thì trống đó kêu. Điệu Latin có thêm conga, bongo và đồ gõ.

Build (cần JDK 17, Android build-tools 35, platform 35; không cần Gradle):

```powershell
powershell -ExecutionPolicy Bypass -File demtrong\build.ps1 -Install -Adb C:\duong-dan\adb.exe
```

- `assets/styles.txt` là các điệu và câu dồn, viết bằng ký tự, sửa được bằng Notepad. Script build kiểm tra lại toàn bộ điệu trước khi đóng gói.
- `src/vn/demtrong/Engine.java` là phần đánh trống, không phụ thuộc Android; `test/EngineTest.java` chạy nó trên máy tính.
- `KitArt.java` vẽ dàn trống bằng code, `KitScene.java` lo chuyển động. `test/preview/` vẽ sân khấu ra ảnh PNG trên máy tính, không cần điện thoại.
- `assets/kit.pcm` tạo bởi `tools/make_kit.py` từ [Virtuosity Drums](https://github.com/sfzinstruments/virtuosity_drums) của Versilian Studios và Karoryfer Samples, giấy phép CC0.

## Giấy phép

MIT — xem file [LICENSE](LICENSE). Thư viện CLAP trong `reaper/clap/third_party/clap` thuộc dự án free-audio/clap, cũng theo giấy phép MIT.
