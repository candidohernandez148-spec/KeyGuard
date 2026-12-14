"""Aplica un perfil local de KeyGuard al APK global de TikTok."""
import argparse
import json
from perfiles import MODOS, perfil, opciones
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


def patch(apk, modo="normal", palabras=(), contador=False, propio=False):
    args = opciones(perfil(modo, palabras, contador))
    local = Path("KeyGuard-0.88.0.mpp").resolve() if propio else None
    if local and not local.is_file():
        raise FileNotFoundError("Ejecuta primero python3 construir.py")
    output = apk.with_name("TikTok-48.2.1-KeyGuard.apk")
    if output.exists():
        raise FileExistsError(f"Ya existe {output}. Muévelo antes de continuar.")
    verify(apk, APK_SHA)
    subprocess.run(["java", "-version"], check=True)
    with tempfile.TemporaryDirectory(dir=apk.parent) as tmp:
        folder = Path(tmp)
        jar = download(folder, MORPHE)
        bundle = local or download(folder, HUSH)
        result = folder / "patched.apk"
        subprocess.run(["java", "-Xmx2g", "-jar", str(jar), "patch",
                        "--exclusive", "-p", str(bundle), *args,
                        "--save-original", "OFF", "-o", str(result), str(apk)], check=True)
        if not result.is_file() or not result.stat().st_size:
            raise ValueError("Morphe no generó el APK.")
        result.rename(output)
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--modo", choices=MODOS, default="limpio")
    parser.add_argument("--bloquear", action="append", default=[], metavar="TEXTO")
    parser.add_argument("--contador", action="store_true", help="Muestra el recuento de filtrados")
    parser.add_argument("--propio", action="store_true", help="Usa el paquete compilado localmente")
    parser.add_argument("--ver", action="store_true", help="Revisar opciones sin descargar ni instalar")
    parser.add_argument("apk", nargs="?", type=Path, help="APK original de TikTok 48.2.1")
    args = parser.parse_args()
    try:
        if args.ver:
            print(json.dumps(perfil(args.modo, args.bloquear, args.contador),
                             ensure_ascii=False, indent=2))
            parser.exit()
        if not args.apk:
            parser.error("Se requiere el APK o --ver")
        if args.modo == "siguiendo" and not args.propio:
            print("Sin --propio se abre Siguiendo sin filtrar autores por relación.")
        print("APK generado:", patch(args.apk.resolve(), args.modo, args.bloquear,
                                     args.contador, args.propio))
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Error: {error}\n")
