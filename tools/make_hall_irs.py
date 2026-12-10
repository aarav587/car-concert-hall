"""
High-quality concert hall impulse responses (IRs) for convolution reverb.

How the IR is built (the same method used by acoustic simulators):
  1. Direct sound       - the sound travelling straight from the stage to you.
  2. Early reflections  - "image source" method: every wall/floor/ceiling bounce
                          of a real hall shape (a shoebox hall, like Vienna's
                          Musikverein), placed at exact sub-sample times with a
                          windowed-sinc, each bounce darker than the last.
  3. Late reverb tail   - decorrelated noise split into octave bands; each band
                          dies away at its own speed (bass lasts longer, treble
                          fades faster), exactly like a real hall's RT60 curve.
  4. Stereo             - an ORTF microphone pair (two cardioids, 17 cm apart,
                          110 degrees) sitting in your seat.

Output: 48 kHz, 24-bit stereo WAV files, energy-normalised so the music keeps
the same loudness with the hall switched on.

Run:  python make_hall_irs.py OUTPUT_FOLDER
"""
import sys, os
import numpy as np
import soundfile as sf
from scipy.signal import butter, sosfiltfilt

FS = 48000
C = 343.0  # speed of sound, m/s
BANDS = np.array([63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000], float)
HALL_RT = np.array([2.8, 2.6, 2.4, 2.2, 2.1, 1.9, 1.6, 1.15, 0.7])  # seconds per band


def add_impulse(buf, t, amp, half=8):
    """Place an impulse at a fractional sample time using a Hann-windowed sinc."""
    n0 = int(np.floor(t))
    frac = t - n0
    k = np.arange(-half + 1, half + 1)
    idx = n0 + k
    ok = (idx >= 0) & (idx < len(buf))
    x = k - frac
    w = 0.5 * (1 + np.cos(np.pi * x / half))
    buf[idx[ok]] += amp * (np.sinc(x) * w)[ok]


def band_weights(n_fft):
    """Complementary octave-band weights (they add up to exactly 1 at every frequency)."""
    f = np.fft.rfftfreq(n_fft, 1 / FS)
    lf = np.log2(np.maximum(f, 1.0))
    lb = np.log2(BANDS)
    W = np.zeros((len(BANDS), len(f)))
    for i in range(len(BANDS)):
        if i == 0:
            W[i] = np.where(lf <= lb[0], 1.0, 0.0)
        else:
            seg = (lf > lb[i - 1]) & (lf <= lb[i])
            W[i][seg] = np.sin(0.5 * np.pi * (lf[seg] - lb[i - 1])) ** 2
        if i < len(BANDS) - 1:
            seg = (lf > lb[i]) & (lf <= lb[i + 1])
            W[i][seg] = np.cos(0.5 * np.pi * (lf[seg] - lb[i])) ** 2
        else:
            W[i][lf > lb[i]] = 1.0
    return W


def make_ir(room, src, seat, rt, drr_db, beta=0.86, max_er_ms=110, seed=1):
    L, Wd, H = room
    length = int(FS * (rt.max() * 1.25 + 0.15))
    rng = np.random.default_rng(seed)

    # ORTF pair facing the stage (the -x direction). Left is -y.
    mics = []
    for side, ang in (("L", np.deg2rad(180 + 55)), ("R", np.deg2rad(180 - 55))):
        pos = np.array(seat) + np.array([0, -0.085 if side == "L" else 0.085, 0])
        mics.append((pos, np.array([np.cos(ang), np.sin(ang), 0.0])))

    direct_dist = np.linalg.norm(np.array(src) - np.array(seat))
    lead = 0.001 * FS                      # 1 ms lead so the sinc is not cut off
    t_shift = direct_dist / C * FS - lead  # remove the travel time to the seat

    er = [[np.zeros(length) for _ in range(3)] for _ in range(2)]  # [mic][order group]
    direct = [np.zeros(length), np.zeros(length)]
    N = int(np.ceil(max_er_ms / 1000 * C / min(L, Wd, H))) + 1
    for nx in range(-N, N + 1):
        for ny in range(-N, N + 1):
            for nz in range(-N, N + 1):
                for px in (0, 1):
                    for py in (0, 1):
                        for pz in (0, 1):
                            img = np.array([(1 - 2 * px) * src[0] + 2 * nx * L,
                                            (1 - 2 * py) * src[1] + 2 * ny * Wd,
                                            (1 - 2 * pz) * src[2] + 2 * nz * H])
                            order = abs(2 * nx - px) + abs(2 * ny - py) + abs(2 * nz - pz)
                            for m, (pos, aim) in enumerate(mics):
                                v = img - pos
                                d = np.linalg.norm(v)
                                t = d / C * FS - t_shift
                                if t >= length or (t - lead) / FS * 1000 > max_er_ms:
                                    continue
                                gain = 0.5 * (1 + np.dot(v / d, aim))       # cardioid
                                amp = gain * (beta ** order) * (direct_dist / d)
                                if order == 0:
                                    add_impulse(direct[m], t, amp)
                                else:
                                    add_impulse(er[m][min(order, 3) - 1], t, amp)

    # Each bounce removes some treble: darken higher-order reflections more.
    cutoffs = [14000, 9000, 6000]
    early = []
    for m in range(2):
        acc = np.zeros(length)
        for g in range(3):
            sos = butter(2, cutoffs[g], fs=FS, output="sos")
            acc += sosfiltfilt(sos, er[m][g])
        early.append(acc)

    # Late tail: octave-band noise, each band decaying at its own RT60.
    t = np.arange(length) / FS
    n_fft = 1 << int(np.ceil(np.log2(length)))
    Wb = band_weights(n_fft)
    raw = rng.standard_normal((2, length))
    coh = 0.25  # a little left/right similarity, like a real hall
    noise = np.vstack([raw[0] + coh * raw[1], raw[1] + coh * raw[0]])
    onset = 0.012
    mix_t = 0.085
    ramp = np.clip((t - onset) / (mix_t - onset), 0, 1)
    ramp = np.sin(0.5 * np.pi * ramp) ** 2
    tail = []
    for m in range(2):
        spec = np.fft.rfft(noise[m], n_fft)
        out = np.zeros(length)
        for b in range(len(BANDS)):
            band = np.fft.irfft(spec * Wb[b], n_fft)[:length]
            # pink balance: equal energy per octave, like real hall reverb
            out += band * np.sqrt(1000.0 / BANDS[b]) * np.exp(-6.91 * t / rt[b])
        tail.append(out * ramp)

    # Set the direct-to-reverberant ratio (how far back in the hall you sit).
    e_dir = sum(np.sum(d ** 2) for d in direct)
    e_er = sum(np.sum(e ** 2) for e in early)
    e_tail = sum(np.sum(x ** 2) for x in tail)
    target_rev = e_dir * 10 ** (-drr_db / 10)
    k = np.sqrt(max(target_rev - e_er, 0.15 * target_rev) / e_tail)
    ir = np.vstack([direct[m] + early[m] + k * tail[m] for m in range(2)])

    # Fade out the very end smoothly, then keep loudness the same as the dry song.
    fade = int(0.05 * FS)
    ir[:, -fade:] *= np.cos(0.5 * np.pi * np.arange(fade) / fade) ** 2
    ir /= np.sqrt(np.mean(np.sum(ir ** 2, axis=1)))
    if np.max(np.abs(ir)) > 0.98:
        ir *= 0.98 / np.max(np.abs(ir))
    return ir.T


def measure_t30(ir, band=None):
    """Schroeder backward integration -> reverb time (checks our own work)."""
    x = ir[:, 0]
    if band:
        x = sosfiltfilt(butter(3, [band / 1.414, band * 1.414], btype="band", fs=FS, output="sos"), x)
    e = np.cumsum((x ** 2)[::-1])[::-1]
    db = 10 * np.log10(e / e[0] + 1e-20)
    i5, i35 = np.argmax(db <= -5), np.argmax(db <= -35)
    return 2 * (i35 - i5) / FS


HALLS = {
    # name: room (L,W,H m), source, seat, RT scale, low-end scale, DRR dB
    "ConcertHall_FrontRow":  ((49, 20, 18), (6, 10, 1.6), (12, 10.6, 1.2), 1.0, 1.0, 3),
    "ConcertHall_CenterSeat": ((49, 20, 18), (6, 10, 1.6), (27, 10.6, 1.2), 1.0, 1.0, -1),
    "ConcertHall_Balcony":   ((49, 20, 18), (6, 10, 1.6), (44, 10.6, 7.0), 1.0, 1.0, -5),
    "ConcertHall_ForCar":    ((49, 20, 18), (6, 10, 1.6), (20, 10.6, 1.2), 0.85, 0.75, 1),
    "Cathedral":             ((90, 34, 30), (10, 17, 1.6), (50, 17.5, 1.2), 2.4, 1.1, -6),
}

if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "."
    os.makedirs(out, exist_ok=True)
    for name, (room, src, seat, rts, lows, drr) in HALLS.items():
        rt = HALL_RT * rts
        rt[:3] *= lows
        ir = make_ir(room, src, seat, rt, drr)
        path = os.path.join(out, name + ".wav")
        sf.write(path, ir, FS, subtype="PCM_24")
        per = "  ".join(f"{int(b)}Hz {measure_t30(ir, b):.2f}" for b in (125, 500, 1000, 4000))
        print(f"{name:24s} RT60 overall {measure_t30(ir):.2f} s | {per}")
