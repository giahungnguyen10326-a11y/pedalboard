# Pedalboard cho REAPER (CLAP và JSFX)

Bản plugin của app Pedalboard, chạy trong REAPER, gồm đủ 14 pedal và 33 preset giống bản web. Có hai bản, tiếng giống hệt nhau:

- **CLAP (native, C++)**: nên dùng khi chơi trực tiếp. Nhẹ CPU hơn JSFX khoảng 3–4 lần.
- **JSFX**: không cần biên dịch, sửa được ngay trong REAPER.

## Cài bản CLAP

Cách nhanh nhất (Windows 64-bit):

1. Tải `Pedalboard.clap` ở trang [Releases](https://github.com/giahungnguyen10326-a11y/pedalboard/releases/latest).
2. Chép vào `%LOCALAPPDATA%\Programs\Common\CLAP\` (dán đường dẫn này vào thanh địa chỉ của File Explorer; chưa có thư mục thì tạo mới).
3. Trong REAPER: **Options → Preferences → Plug-ins → CLAP → Re-scan**. Plugin có tên **Pedalboard (O0987)** trong FX Browser, mục CLAP.

Tự build từ mã nguồn: các lệnh trong file này chạy bằng PowerShell, tại thư mục gốc của repo. Chạy `build.bat` (xem bên dưới), rồi cài bằng:

```powershell
powershell -ExecutionPolicy Bypass -File .\reaper\clap\install.ps1
```

Script chép `clap\build\Pedalboard.clap` vào thư mục CLAP ở trên.

### Giao diện

Mở plugin là thấy một pedalboard: các pedal như hộp kim loại thật đặt trên thanh ray nhôm, cùng thứ tự và màu với bản web.

- Phần đầu có ô **Preset** hiện trên màn hình LCD:
  - ◀ ▶ để chuyển preset kế bên;
  - bấm vào tên preset để mở menu, preset xếp theo nhóm.
- Hai núm **Input** và **Master**, mỗi núm có đồng hồ mức kiểu dải đèn LED: xanh dưới -12 dB, vàng từ -12 dB, đỏ từ -3 dB.
- Các công tắc **Kênh vào**, **Chất lượng tầng méo** và **Vị trí Phaser**.
- Mỗi pedal:
  - bấm **nút giẫm** (nút crôm ở dưới) hoặc phần tên để bật/tắt. Đèn đỏ sáng là đang bật, pedal tắt thì tối lại;
  - các nút như Auto/Pedal hay Room/Hall/Plate bấm trực tiếp;
  - pedal màu tối (Wah, Amp, Cab) có núm bạc, các pedal khác có núm đen; pedal Mèo màu hồng có hình con mèo nhắm mắt khi tắt, mở mắt phát sáng khi bật.
- Khi khung thấp quá, ví dụ Docker chỉ cao 440–530 px ở màn hình 1080p, bảng bỏ nút giẫm để vừa khung. Lúc đó bấm vào phần tên để bật/tắt.
- Núm vặn:
  - kéo chuột lên/xuống để vặn, giữ Shift để vặn chậm;
  - lăn chuột cũng vặn được;
  - bấm đúp để trả về mặc định.
- Vặn núm trên giao diện là REAPER ghi nhận ngay, nên ghi automation được.
- Lúc mở, cửa sổ tự chọn cỡ vừa màn hình. Kéo góc cửa sổ thành cỡ nào cũng được, bảng tự xếp lại:
  - khung rộng và thấp: các pedal xếp thành một hoặc hai hàng, núm của mỗi pedal nằm trên một dòng;
  - khung hẹp và cao: pedal xếp thành nhiều hàng.
- Bảng tự chọn độ phóng to sao cho vừa khung. Nếu khung quá nhỏ, bảng giữ cỡ chữ còn đọc được và cho cuộn:
  - lăn chuột ở chỗ không có núm để cuộn;
  - hoặc kéo thanh cuộn mảnh ở mép phải.
- **Ctrl + lăn chuột**: phóng to hoặc thu nhỏ bằng tay. Mức này được nhớ cho tới khi tắt REAPER.
- Bấm đúp vào chỗ trống: trở về chế độ tự chọn cỡ.

### Gắn bảng vào cửa sổ REAPER (Docker)

Cửa sổ FX mặc định nổi đè lên màn hình. Muốn bảng nằm luôn trong cửa sổ chính của REAPER:

1. Mở cửa sổ FX của track (nút **FX**).
2. Trên thanh menu của cửa sổ FX, mở menu **FX** rồi chọn **Dock FX window in Docker**. Bảng chuyển xuống khung Docker, thường là dưới vùng track.
3. Kéo mép trên của Docker để chỉnh chiều cao, bảng tự xếp lại theo khung. Ở màn hình 1920×1080 mức 150%:
   - Docker cao khoảng 440 px: thấy hết bảng, không phải cuộn, nhưng không có nút giẫm;
   - cao từ khoảng 540 px: có thêm nút giẫm.
4. Muốn tách ra lại: vào menu **FX** lần nữa, bỏ chọn mục đó.

Thêm:

- **Alt+D** ẩn hoặc hiện Docker.
- Kéo cột danh sách FX bên trái cho hẹp lại để bảng có thêm chỗ.
- Muốn cửa sổ FX nào mở ra cũng tự vào Docker: **Options → Preferences → Plug-ins**, bật **Auto-dock new FX chain windows**.

Giao diện vẽ bằng Direct2D (`clap/gui.h`), không cần thư viện ngoài và không dùng ảnh: khối 3D, bóng đổ và ánh kim đều vẽ bằng dải màu chuyển. Phần tĩnh được vẽ sẵn vào một ảnh đệm, nên khi đồng hồ mức nhảy, mỗi khung hình chỉ vẽ lại phần đồng hồ.

Muốn dùng danh sách thanh trượt kiểu cũ, bấm nút **UI** ở góc phải cửa sổ FX của REAPER.

Các núm theo thang log (thời gian delay, decay reverb, tốc độ LFO...) chạy từ 0 đến 1 trên thanh trượt của REAPER, còn chữ bên cạnh vẫn hiện giá trị thật (ms, s, Hz).

Build lại (cần Visual Studio Build Tools 2022 và Node):

```powershell
.\reaper\clap\build.bat
```

Lệnh này sinh `clap/params_gen.h` từ `js/effects.js` và `js/presets.js`, rồi biên dịch `clap/pedalboard.cpp` với header CLAP trong `clap/third_party/clap` (free-audio/clap 1.2.11, MIT).

## Cài bản JSFX

Cách nhanh nhất: tải `Pedalboard.jsfx` ở trang [Releases](https://github.com/giahungnguyen10326-a11y/pedalboard/releases/latest). Trong REAPER chọn **Options → Show REAPER resource path in explorer/finder**, chép file vào thư mục `Effects`, rồi thêm FX **Pedalboard** (mục JS) vào track.

Hoặc từ thư mục gốc của repo:

```powershell
powershell -ExecutionPolicy Bypass -File .\reaper\install.ps1
```

Script chép `Pedalboard.jsfx` vào `%APPDATA%\REAPER\Effects\Pedalboard\`. Nếu REAPER đang mở, bấm F5 trong FX Browser.

## Nối sound card

Dùng được với mọi sound card (audio interface) có cổng cắm guitar, thường ghi là **Instrument**, **Inst** hoặc **Hi-Z**. Ví dụ: M-Audio M-Track Solo, Focusrite Scarlett Solo, Behringer UMC22.

1. **Options → Preferences → Audio → Device**: Audio system chọn **ASIO**, driver là driver ASIO của sound card (tải từ trang của hãng nếu chưa có). Sound card không có driver ASIO riêng thì dùng **ASIO4ALL** hoặc **WASAPI**, nhưng độ trễ sẽ cao hơn. Block size 64–128 samples, 48000 Hz.
2. Tạo track (Ctrl+T). Bấm nút Record arm (chấm đỏ) của track.
3. Bấm vào ô input của track: **Input: Mono →** chọn đúng cổng đang cắm guitar. Số thứ tự cổng thường in cạnh jack trên sound card. Ví dụ ở M-Track Solo, cổng Instrument là Input 2.
4. Bật **Record monitoring** (biểu tượng loa cạnh nút arm) để nghe tiếng đã qua effect.
5. Bấm nút **FX** của track, tìm **Pedalboard**. Nên chọn bản CLAP **Pedalboard (O0987)**.
6. Chọn preset ở slider đầu tiên. Nếu nghe hai lớp tiếng, hãy tắt direct monitoring trên soundcard.

Chỉnh bất kỳ núm nào thì preset sẽ chuyển sang "— Tuỳ chỉnh —". Muốn lưu, dùng nút **+** (Save preset) ở đầu cửa sổ FX của REAPER.

## Các slider

- **Preset**: 33 preset. Chọn preset sẽ nạp toàn bộ núm.
- **Kênh vào**: để "Trộn trái + phải" khi track input là Mono.
- **Input / Master**: giống hai núm Input và Master trên web.
- **Chất lượng tầng méo**:
  - Cao: oversampling 2x, ít răng cưa ở preset méo nặng.
  - Tiết kiệm CPU: tắt oversampling, nhẹ hơn khoảng 25% ở các preset méo.
- **Vị trí Phaser**: sau EQ, hoặc trước Wah/Overdrive như preset Phaser 70s.
- Mỗi pedal có một dòng **━━ TÊN ━━** để bật/tắt, theo sau là các núm của pedal đó. Thứ tự pedal cố định như mặc định trên web.

## Khác bản web

- Reverb là mạng delay phản hồi (FDN 8 dòng) thay cho convolution. Độ to đã được chỉnh khớp với bản web.
- Delay giữ stereo cho tiếng gốc. Bản web gộp về mono ở pedal Delay.
- Thứ tự pedal không kéo-thả được. Chỉ Phaser đổi được chỗ.

## Chơi trực tiếp không bị rè

- Dùng driver **ASIO** của hãng sound card. Tránh WASAPI và DirectSound nếu có ASIO.
- Block size: bắt đầu ở 128 samples. Nếu còn rè thì tăng lên 256. Độ trễ khoảng 5–8 ms, vẫn chơi bình thường.
- Dùng bản CLAP thay cho JSFX.
- Chỉnh **Chất lượng tầng méo → Tiết kiệm CPU** nếu máy yếu.
- Windows: chọn power plan **High performance** và cắm sạc nếu là laptop. Laptop chạy pin hoặc quá nóng sẽ bị bóp xung CPU, khi đó plugin nào cũng dễ rè.
- Mỗi khi đổi số trong Preferences, bật/tắt Record monitoring một lần để REAPER áp dụng.

## Kiểm tra

`output/reaper_test/run.ps1` cài plugin và render `test.rpp` bằng REAPER: một đoạn DI 4 giây lặp lại, automation đổi lần lượt 33 preset. Kết quả `render.wav` so với bản web (cùng đoạn DI, render bằng `js/effects.js`):

- độ to lệch trong khoảng ±1 dB;
- độ sáng lệch trong vòng 4% (Pad vô tận ~10%).

`output/reaper_test/run_clap.ps1` render cùng project với bản CLAP (`test_clap.rpp`). Kết quả khớp bản JSFX: sai khác dưới -157 dB ở cả 33 preset.

`clap/build/clap_test.exe` là host CLAP nhỏ để test mà không cần REAPER. Nó xử lý file theo từng khối như khi chơi trực tiếp và báo % CPU của từng preset:

`clap/build/gui_test.exe` mở giao diện trong một cửa sổ gần như trong suốt, cho âm thanh chạy qua plugin, giả lập các thao tác và lưu ảnh chụp (BMP) sau mỗi thao tác. Các thao tác:

- `x,y`: bấm chuột;
- `size:WxH`: đổi cỡ khung như khi dock vào Docker;
- `wheel:x,y,delta`: lăn chuột; `zoom:x,y,delta` là lăn chuột có giữ Ctrl;
- `dbl:x,y`: bấm đúp;
- `drag:x,y,x2,y2`: kéo chuột;
- `scale:S`: tỉ lệ màn hình, ví dụ `scale:1.5` cho mức 150%.

Mô tả chi tiết nằm ở phần chú thích đầu file `clap/test/gui_test.cpp`. Trong hai ví dụ dưới đây, `di.wav` là một bản thu guitar DI bất kỳ (chưa qua effect). Ví dụ đầu bấm ▶ hai lần:

```powershell
.\reaper\clap\build\gui_test.exe .\reaper\clap\build\Pedalboard.clap di.wav shot 1354,52 1354,52
```

```powershell
.\reaper\clap\build\clap_test.exe .\reaper\clap\build\Pedalboard.clap di.wav out.wav 128 4 1
```

## Sửa

`Pedalboard.jsfx` được sinh tự động, đừng sửa trực tiếp:

- Phần DSP viết bằng EEL2 trong `dsp.eel`. Bản CLAP chép lại DSP này, từng dòng một, trong `clap/pedalboard.cpp`. Sửa DSP thì sửa cả hai file, rồi chạy `run.ps1` và `run_clap.ps1` để so sánh.
- Slider và preset được lấy từ `js/effects.js` và `js/presets.js`.

Sửa xong thì chạy lại:

```powershell
node reaper/build.js
```

Với bản CLAP, chạy `clap\build.bat` (lệnh này tự chạy `clap/gen.js`). Cả hai bản đọc pedal và preset qua `reaper/model.js`.

Lưu ý khi viết EEL2:

- Tên biến không phân biệt hoa thường: `lp` chính là `LP`.
- Không có cách viết số mũ (`1e-20`). `build.js` báo lỗi nếu gặp.
