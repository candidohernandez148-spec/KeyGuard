"""Compila en una copia temporal de HushFeed con el filtro propio de KeyGuard."""
import os
import sys
import zipfile
from pathlib import Path
import shutil
import subprocess
import tempfile

REV = "a756b5586d4c3ebd3cec038fd1f93df8c9f83743"
SOURCE = "extensions/tiktok/src/main/java/app/morphe/extension/tiktok/feedfilter"
HOOK = "        boolean seenHeldBack = isTikTokFeedItemList(owner)"
RULE = """        if (isTikTokFollowFeedList(owner) && KeyGuardFollowing.INSTANCE.getEnabled()) {
            activeContentFilters.add(KeyGuardFollowing.INSTANCE);
        }
"""


def integrate(folder):
    target = folder / "FeedItemsFilter.java"
    code = target.read_text(encoding="utf-8")
    if code.count(HOOK) != 1 or "KeyGuardFollowing" in code:
        raise ValueError("Versión de FeedItemsFilter incompatible")
    shutil.copyfile(Path(__file__).with_name("KeyGuardFollowing.java"),
                    folder / "KeyGuardFollowing.java")
    target.write_text(code.replace(HOOK, RULE + HOOK), encoding="utf-8")


def pin_bom(root):
    # Same POM checksum as SysAdminDoc/HushGram and HushFacebook.
    metadata = root / "gradle/verification-metadata.xml"
    xml = metadata.read_text(encoding="utf-8")
    component = """      <component group="org.jetbrains.kotlinx" name="kotlinx-coroutines-bom" version="1.8.0">
         <artifact name="kotlinx-coroutines-bom-1.8.0.pom">
            <sha256 value="1239e9dbe1397cd5971342956b2511bc3ace7b641842e4372a088dcfa8b9ad55"/>
         </artifact>
      </component>
"""
    metadata.write_text(xml.replace("</components>", component + "</components>"), encoding="utf-8")


def build():
    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    if not sdk or not Path(sdk).is_dir():
        raise ValueError("Configura ANDROID_HOME con la ruta del SDK de Android")
    output = Path("KeyGuard-0.88.0.mpp")
    if output.exists():
        raise FileExistsError(output)
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp) / "source"
        subprocess.run(["git", "clone", "--depth", "1", "--branch", "v0.88.0",
                        "https://github.com/SysAdminDoc/HushFeed.git", str(root)], check=True)
        if subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip() != REV:
            raise ValueError("La revisión de HushFeed no coincide")
        integrate(root / SOURCE)
        pin_bom(root)
        (root / "local.properties").write_text(
            "sdk.dir=" + Path(sdk).resolve().as_posix() + "\n", encoding="utf-8")
        wrapper = "gradlew.bat" if os.name == "nt" else "gradlew"
        options = []
        if sys.platform.startswith("linux"):
            tools = Path(sdk) / "build-tools"
            versions = [p for p in tools.glob("*/aapt2")
                        if all(x.isdigit() for x in p.parent.name.split("."))]
            aapt = max(versions, key=lambda p: tuple(map(int, p.parent.name.split("."))))
            options.append(f"-Pandroid.aapt2FromMavenOverride={aapt.resolve()}")
        if os.environ.get("KEYGUARD_SOURCE_ZIP") == "1":
            with zipfile.ZipFile("KeyGuard-source.zip", "w", zipfile.ZIP_DEFLATED) as archive:
                for file in root.rglob("*"):
                    rel = file.relative_to(root)
                    if ".git" not in rel.parts and file.is_file() and rel.name != "local.properties":
                        archive.write(file, str(rel))
        subprocess.run([str(root / wrapper), "--no-daemon", *options, ":patches:buildAndroid"],
                       cwd=root, check=True)
        bundle, = (root / "patches/build/release").glob("patches-*.mpp")
        shutil.copyfile(bundle, output)
    print(output)


if __name__ == "__main__":
    build()
