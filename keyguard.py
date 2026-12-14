"""Aplica únicamente Feed filter de HushFeed al APK global de TikTok."""
import argparse
import hashlib
import shutil
import subprocess
import tempfile
import urllib.request
from pathlib import Path

APK_SHA = "63b2eb96101f04ac7b1900b2008efaff2b82f7ce474488ef8cd1c903f4efdc3c"
MORPHE = ("MorpheApp/morphe-desktop", "2.7.0", "morphe-desktop-2.7.0-all.jar",
          "7d6a28a58bd772f80646f6c4aa3bf5fae7836ded0702705750a5bd5d6144b583")
HUSH = ("SysAdminDoc/HushFeed", "0.88.0", "patches-0.88.0.mpp",
        "266c24836890a11f499109b1865cd491c90a4a245152d1a484dfea68e7f9ec90")


def verify(path, expected):
    with path.open("rb") as stream:
        actual = hashlib.file_digest(stream, "sha256").hexdigest()
    if actual != expected:
        raise ValueError(f"SHA-256 incorrecto para {path.name}. Se canceló el proceso.")


def download(folder, asset):
    repo, version, name, digest = asset
    path = folder / name
    url = f"https://github.com/{repo}/releases/download/v{version}/{name}"
    print(f"Descargando {name}...")
    with urllib.request.urlopen(url, timeout=90) as response, path.open("xb") as out:
        shutil.copyfileobj(response, out)
    verify(path, digest)
    return path


def patch(apk):
    output = apk.with_name("TikTok-48.2.1-KeyGuard.apk")
    if output.exists():
        raise FileExistsError(f"Ya existe {output}. Muévelo antes de continuar.")
    verify(apk, APK_SHA)
    subprocess.run(["java", "-version"], check=True)
    with tempfile.TemporaryDirectory(dir=apk.parent) as tmp:
        folder = Path(tmp)
        jar = download(folder, MORPHE)
        bundle = download(folder, HUSH)
        result = folder / "patched.apk"
        subprocess.run(["java", "-Xmx2g", "-jar", str(jar), "patch",
                        "--exclusive", "-p", str(bundle), "-e", "Feed filter",
                        "--save-original", "OFF", "-o", str(result), str(apk)], check=True)
        if not result.is_file() or not result.stat().st_size:
            raise ValueError("Morphe no generó el APK.")
        result.rename(output)
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="APK original de TikTok 48.2.1")
    args = parser.parse_args()
    try:
        print("APK generado:", patch(args.apk.resolve()))
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Error: {error}\n")
