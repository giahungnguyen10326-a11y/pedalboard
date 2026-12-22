"""Trộn các file mẫu của Virtuosity Drums (CC0) thành assets/kit.pcm + kit.txt.

Dùng: python make_kit.py <thư mục samples>
Mỗi file nằm trong thư mục đó với tên = đường dẫn trong repo sfzinstruments/virtuosity_drums,
thay "/" bằng "__". Chạy với --list để in danh sách file cần có.
Kết quả: PCM 16 bit, stereo, 48 kHz; kit.txt ghi "tên lớp vị-trí số-khung điểm-gõ" cho từng lần đánh.
Điểm gõ = số khung từ đầu mẫu đến lúc tai nghe thấy tiếng (shaker, hi-hat đạp có đoạn lấy đà).
Lớp: 1 = nhẹ, 2 = thường, 3 = mạnh.
"""
import os, sys
import numpy as np
from math import gcd

sys.stdout.reconfigure(encoding='utf-8')
SR = 48000
PERC = 'perc'
R = lambda fmt, *n: [fmt % i for i in n]

# tên: (độ to đích dB, độ dài tối đa giây, {mic: hệ số}, thư mục, {lớp: [tên mẫu]})
SOUNDS = {
    'kick':   (-13.0, 0.9, {'kickmic': 1.0, 'oh': 0.7}, 'kick', {
        1: R('kick_snon_vl2_rr%d', 1, 2, 3), 2: R('kick_snon_vl3_rr%d', 1, 2, 3, 4), 3: R('kick_snon_vl4_rr%d', 1, 2, 3, 4)}),
    'snare':  (-13.0, 0.9, {'snaremic': 0.8, 'oh': 1.0}, 'snare', {
        1: R('snare_center_vl%d', 6, 8, 10, 12), 2: R('snare_center_vl%d', 22, 23, 24, 25), 3: R('snare_center_vl%d', 32, 33, 34, 35)}),
    'xstick': (-18.0, 0.5, {'snaremic': 0.7, 'oh': 1.0}, 'snare', {2: R('snare_crossstick_vl%d', 11, 12, 13, 14)}),
    'hhc':    (-25.0, 0.35, {'mid': 0.6, 'oh': 1.0}, 'hh', {
        1: R('hh_closed_vl2_rr%d', 1, 2, 3, 4), 2: R('hh_closed_vl3_rr%d', 1, 2, 3, 4), 3: R('hh_closed_vl4_rr%d', 1, 2, 3, 4)}),
    'hho':    (-22.0, 1.6, {'mid': 0.6, 'oh': 1.0}, 'hh', {2: R('hh_half_vl3_rr%d', 1, 2), 3: R('hh_open_vl2_rr%d', 1, 2)}),
    'hhp':    (-28.0, 0.35, {'mid': 0.6, 'oh': 1.0}, 'hh', {2: R('hh_pedal_vl2_rr%d', 1, 2)}),
    'ride':   (-24.0, 3.0, {'oh': 1.0}, 'ride', {
        1: R('ride_ride_vl1_rr%d', 1, 2), 2: R('ride_ride_vl2_rr%d', 1, 2, 3), 3: R('ride_ride_vl3_rr%d', 1, 2)}),
    'crash':  (-16.0, 4.5, {'oh': 1.0}, 'crash', {2: ['crash_crash_vl2_rr1'], 3: R('crash_crash_vl3_rr%d', 1, 2)}),
    'tomh':   (-14.0, 1.3, {'mid': 0.7, 'oh': 1.0}, 'htom', {2: R('htom_center_vl%d', 9, 10, 11), 3: R('htom_center_vl%d', 13, 14, 15)}),
    'toml':   (-13.5, 1.6, {'mid': 0.7, 'oh': 1.0}, 'ltom', {2: R('ltom_center_vl%d', 9, 10, 11), 3: R('ltom_center_vl%d', 13, 14, 15)}),
    'conga':  (-17.0, 0.9, None, PERC, {2: R('Conga_22_HitN_51_100_rr%d', 1, 2, 3), 3: R('Conga_22_HitN_101_127_rr%d', 3, 4)}),
    'congam': (-20.0, 0.6, None, PERC, {2: R('Conga_17_HitHM1_71_127_rr%d', 1, 2, 4)}),
    'tumba':  (-16.5, 0.9, None, PERC, {2: R('Tumba_24_HitN_71_100_rr%d', 1, 2), 3: R('Tumba_24_HitN_101_127_rr%d', 4, 5)}),
    'bongoh': (-21.0, 0.6, None, PERC, {2: R('BongoH_Hit1_v2_rr%d', 3, 4, 5)}),
    'bongol': (-20.0, 0.7, None, PERC, {2: R('BongoL_Hit1_v2_rr%d', 3, 4, 5)}),
    'claves': (-23.0, 0.5, None, PERC, {2: R('Claves1_Hit_v2_rr%d', 1, 2)}),
    'guirol': (-25.0, 0.9, None, PERC, {2: R('Guiro_Med_rr%d', 1, 2)}),
    'guiros': (-26.0, 0.7, None, PERC, {2: R('Guiro_Fast_rr%d', 3, 5)}),
    'shaker': (-27.0, 0.5, None, PERC, {2: R('LShaker_Shake1U_rr%d', 2, 3, 5), 3: R('LShaker_Shake1D_rr%d', 2, 3, 5)}),
    'cowbell':(-23.0, 0.6, None, PERC, {2: R('Cowbell1_Normal_v2_rr%d', 1, 2)}),
    'tamb':   (-25.0, 0.6, None, PERC, {2: R('Tamb1_Shake_rr%d', 3, 5)}),
}
HEADROOM = -5.0   # hạ chung để snare mạnh không chạm trần 16 bit; Engine bù lại
LAYER_DB = {1: -11.0, 2: -4.0, 3: 0.0}   # chênh lệch độ to giữa các lớp


def read(path, secs):
    import soundfile as sf
    from scipy.signal import resample_poly
    x, sr = sf.read(path, always_2d=True, frames=int(secs * sf.info(path).samplerate))
    if x.shape[1] == 1:
        x = np.repeat(x, 2, axis=1)
    if sr != SR:
        g = gcd(sr, SR)
        x = resample_poly(x, SR // g, sr // g, axis=0)
    return x


def peq(x, f, db, q):
    from scipy.signal import lfilter
    a = 10 ** (db / 40); w = 2 * np.pi * f / SR; al = np.sin(w) / (2 * q)
    b = np.array([1 + al * a, -2 * np.cos(w), 1 - al * a]); c = np.array([1 + al / a, -2 * np.cos(w), 1 - al / a])
    return lfilter(b / c[0], c / c[0], x, axis=0)


def boxcar(p, n):
    c = np.cumsum(np.concatenate([np.zeros(n), p, np.zeros(n)]))
    return (c[n:] - c[:-n]) / n


def loudness(x):
    """Độ to lớn nhất trong cửa sổ 100 ms, có lọc K (gần với tai nghe)."""
    from scipy.signal import lfilter
    y = lfilter([1.53512485958697, -2.69169618940638, 1.19839281085285], [1, -1.69065929318241, 0.73248077421585], x, axis=0)
    y = lfilter([1, -2, 1], [1, -1.99004745483398, 0.99007225036621], y, axis=0)
    return 10 * np.log10(boxcar((y ** 2).mean(axis=1), 4800).max() + 1e-12)


def index_files(folder):
    return {os.path.basename(f.replace('__', '/')): os.path.join(folder, f) for f in os.listdir(folder)}


def main(folder):
    files = index_files(folder)
    out, lines, pos = [], [], 0
    print('%-8s lớp  lần  gõ(ms)   đỉnh   dài(s)' % 'tiếng')
    for name, (target, maxlen, mics, sub, layers) in SOUNDS.items():
        for layer, stems in layers.items():
            for k, stem in enumerate(stems):
                if sub == PERC:
                    parts = [(1.0, files[stem + '_Close.wav']), (0.8, files[stem + '_Mid.wav'])]
                else:
                    parts = [(g, files['%s_%s.flac' % (m, stem)]) for m, g in mics.items()]
                xs = [(g, read(p, maxlen + 0.2)) for g, p in parts]
                # cân các micro về cùng độ to trước khi trộn theo hệ số
                n = max(len(x) for _, x in xs)
                mix = np.zeros((n, 2))
                for g, x in xs:
                    mix[:len(x)] += x * g * 10 ** ((-20 - loudness(x)) / 20)
                if name == 'kick':   # rõ tiếng dùi trên loa điện thoại, bớt đục
                    mix = peq(peq(peq(mix, 75, 3, 0.9), 350, -4, 1.0), 3200, 5, 0.8)
                # đầu tiếng: chỗ đầu tiên vượt -24 dB so với đỉnh, chừa 1 ms
                a = np.abs(mix).max(axis=1); pk = a.max()
                on = int(np.argmax(a > pk * 10 ** (-24 / 20)))
                st = max(0, on - SR // 1000)
                y = mix[st:st + int(maxlen * SR)].copy()
                fi = min(24, len(y)); y[:fi] *= np.linspace(0, 1, fi)[:, None]
                # đuôi: bỏ phần dưới -58 dB, tắt dần
                e = np.sqrt(boxcar((y ** 2).mean(axis=1), 480)[240:240 + len(y)])
                last = np.nonzero(e > e.max() * 10 ** (-58 / 20))[0]
                y = y[:min(len(y), last[-1] + 480)]
                fo = min(len(y) // 3, int(0.25 * SR))
                y[-fo:] *= (0.5 + 0.5 * np.cos(np.linspace(0, np.pi, fo)))[:, None]
                y *= 10 ** ((target + HEADROOM + LAYER_DB[layer] - loudness(y)) / 20)
                env = np.sqrt(boxcar((y ** 2).mean(axis=1), 96)[:len(y)])
                anchor = min(int(np.argmax(env > env.max() * 10 ** (-7 / 20))), SR // 25)
                peak = np.abs(y).max()
                if peak > 0.98:
                    y *= 0.98 / peak
                out.append((np.clip(y, -1, 1) * 32767).round().astype('<i2'))
                lines.append('%s %d %d %d %d' % (name, layer, pos, len(y), anchor))
                pos += len(y)
                print('%-8s  %d    %d   %6.1f   %5.2f  %5.2f' % (name, layer, k + 1, anchor / 48.0, peak, len(y) / SR))
    dst = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets')
    np.concatenate(out).tofile(os.path.join(dst, 'kit.pcm'))
    open(os.path.join(dst, 'kit.txt'), 'w', newline='\n').write('\n'.join(lines) + '\n')
    print('%d mẫu, %.1f giây, %.1f MB' % (len(lines), pos / SR, pos * 4 / 1e6))


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    if sys.argv[1] == '--list':
        for n, (_, _, mics, sub, layers) in SOUNDS.items():
            for stems in layers.values():
                for s in stems:
                    print('\n'.join([s + '_Close.wav', s + '_Mid.wav'] if sub == PERC else ['%s_%s.flac' % (m, s) for m in mics]))
    else:
        main(sys.argv[1])
