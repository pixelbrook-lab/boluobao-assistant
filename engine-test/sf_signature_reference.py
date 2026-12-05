import hashlib
import json
import sys
from pathlib import Path


def v2_sign(salt, nonce, device_token, timestamp_ms):
    nonce = nonce.upper()
    device_token = device_token.upper()
    long_nonce = (nonce * 4).encode("ascii")

    def index_calc(x):
        x0 = long_nonce[x]
        return x0 - (x0 // 0x24) * 0x24

    offset1, offset2, offset3, offset4 = (index_calc(i) for i in range(1, 5))
    mask = (
        long_nonce[offset1:offset1 + 13]
        + long_nonce[offset2:offset2 + 16]
        + long_nonce[offset3:offset3 + 36]
        + long_nonce[offset4:offset4 + 36]
    )
    source = (str(timestamp_ms) + salt + device_token + nonce).encode("ascii")
    mixed = "".join(chr((source[i] + mask[i]) >> 1) for i in range(101))
    a, b = mixed[:13], mixed[13:29]
    c, d = mixed[29:65], mixed[65:]
    reordered = d + a + c + b
    final = []
    for char in reordered:
        code = ord(char)
        if code < 0x30:
            final.append(chr(0x39) if 0x39 < code + 19 < 0x41 else chr(code + 19))
        elif 0x39 < code < 0x41 or 0x5A < code < 0x61:
            final.append(chr(code + 19))
        else:
            final.append(char)
    return hashlib.md5("".join(final).encode("utf-8")).hexdigest().upper()


def legacy_sign(salt, nonce, device_token, timestamp_ms):
    source = nonce.upper() + str(timestamp_ms) + device_token.upper() + salt
    return hashlib.md5(source.encode("utf-8")).hexdigest().upper()


def header(salt, variant, nonce, device_token, timestamp_ms):
    nonce = nonce.upper()
    device_token = device_token.upper()
    sign = (v2_sign if variant == "V2" else legacy_sign)(
        salt, nonce, device_token, timestamp_ms
    )
    return (
        f"nonce={nonce}&timestamp={timestamp_ms}"
        f"&devicetoken={device_token}&sign={sign}"
    )


def vectors():
    current = "lPQDb9AKO7$LjkPG"
    old = "FN_Q29XHVmfV3mYX"
    oldest = "FMLxgOdsfxmN!Dt4"
    nonce1 = "00112233-4455-6677-8899-aabbccddeeff"
    nonce2 = "C7DC5CAD-31CF-4431-8635-B415B75BF4F3"
    nonce3 = "EE94F4D4-CC0B-43B6-BFF2-6CB72CE8698B"
    nonce4 = "12345678-9ABC-DEF0-1234-56789ABCDEF0"
    nonce5 = "FFFFFFFF-0000-1111-AAAA-555555555555"
    nonce6 = "0F1E2D3C-4B5A-6978-8796-A5B4C3D2E1F0"
    device1 = "910d166a-736e-3231-8b21-8d12dfd75f16"
    device2 = "240A90CC-4C40-32C7-B44E-D4CF9E670605"
    device3 = "F632BBEC-F075-39B5-A2C8-3234F5CBF99D"
    specs = [
        (current, "V2", nonce1, device1, 1700000000000),
        (current, "V2", nonce2, device2, 1712345678901),
        (current, "V2", nonce3, device3, 1723456789012),
        (current, "V2", nonce4, device1, 1734567890123),
        (current, "V2", nonce5, device2, 1745678901234),
        (current, "V2", nonce6, device3, 1756789012345),
        (current, "LEGACY", nonce1, device1, 1700000000000),
        (old, "LEGACY", nonce2, device2, 1712345678901),
        (oldest, "LEGACY", nonce3, device3, 1723456789012),
        (old, "LEGACY", nonce4, device1, 1734567890123),
    ]
    return [
        {
            "salt": salt,
            "variant": variant,
            "nonce": nonce,
            "deviceToken": device,
            "timestampMs": timestamp,
            "expected": header(salt, variant, nonce, device, timestamp),
        }
        for salt, variant, nonce, device, timestamp in specs
    ]


if __name__ == "__main__":
    destination = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).with_name("signature_vectors.json")
    destination.write_text(json.dumps(vectors(), indent=2), encoding="utf-8")
    print(f"Wrote {len(vectors())} vectors to {destination}")
