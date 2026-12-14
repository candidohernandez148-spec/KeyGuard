import subprocess
import tempfile
import unittest
from pathlib import Path

import construir
from perfiles import opciones, perfil


class Profiles(unittest.TestCase):
    def test_normal(self):
        self.assertEqual(opciones(perfil("normal")), ["-e", "Feed filter"])

    def test_limpio(self):
        p = perfil("limpio")
        self.assertEqual(set(p), {"Feed filter", "Hide already seen videos"})
        self.assertTrue(p["Hide already seen videos"]["hide_seen_videos"])
        self.assertEqual(p["Feed filter"], dict.fromkeys([
            "remove_ads", "hide_paid_partnership", "hide_shop",
            "hide_live", "hide_live_replays", "hide_ai_generated"], True))

    def test_siguiendo(self):
        p = perfil("siguiendo", [" #México ", "#MÉXICO", "venta flash"], True)
        self.assertEqual(p["Feed tab navigation"], {"start_page": "following"})
        self.assertTrue(p["Feed filter"]["following_latest_first"])
        self.assertIn("-Oblocked_caption_words=#México,venta flash", opciones(p))
        self.assertIn("-Ofeed_filter_count_pill=true", opciones(p))

    def test_bad_input(self):
        for text in [" ", "#", "a,b", "a\nb", "a=b", '"', "a" * 161]:
            with self.assertRaises(ValueError):
                perfil("limpio", [text])
        with self.assertRaises(ValueError):
            perfil("invalid")

    def test_integration(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            target = base / "FeedItemsFilter.java"
            target.write_text(construir.HOOK)
            construir.integrate(base)
            self.assertIn(construir.RULE, target.read_text())
            with self.assertRaises(ValueError):
                construir.integrate(base)

    def test_java(self):
        # Minimal test doubles for TikTok and the HushFeed extension.
        pkg = "app.morphe.extension.tiktok."
        feed = pkg + "feedfilter"
        model = "com.ss.android.ugc.aweme.feed.model"
        sources = {
            model + ".Aweme": "public class Aweme { public Object author; }",
            pkg + "settings.Settings": """public class Settings {
                public static final Settings START_PAGE = new Settings();
                public static String page;
                public String get() { return page; }
            }""",
            pkg + "blockauthor.Reflect": """public class Reflect {
                public static Object property(Object obj, String getter, String field) {
                    try { return obj.getClass().getField(field).get(obj); }
                    catch (ReflectiveOperationException e) { return null; }
                }
            }""",
            feed + ".IFilter": """public interface IFilter {
                boolean getEnabled();
                boolean getFiltered(com.ss.android.ugc.aweme.feed.model.Aweme item);
            }""",
            feed + ".Check": """import com.ss.android.ugc.aweme.feed.model.Aweme;
                import app.morphe.extension.tiktok.settings.Settings;
                public class Check {
                    public Object followStatus;
                    public static void main(String[] args) {
                        IFilter f = KeyGuardFollowing.INSTANCE;
                        Settings.page = "tiktok";
                        assert !f.getEnabled();
                        Settings.page = "following";
                        assert f.getEnabled();
                        Aweme item = new Aweme();
                        assert !f.getFiltered(null) && !f.getFiltered(item);
                        Check author = new Check();
                        item.author = author;
                        for (Object status : new Object[]{1,2,-1,3,null,"0"}) {
                            author.followStatus = status;
                            assert !f.getFiltered(item);
                        }
                        author.followStatus = 0;
                        assert f.getFiltered(item);
                    }
                }""",
        }
        with tempfile.TemporaryDirectory() as temp:
            files = ["KeyGuardFollowing.java"]
            for key, body in sources.items():
                package, name = key.rsplit(".", 1)
                path = Path(temp) / (name + ".java")
                path.write_text(f"package {package};\n{body}")
                files.append(str(path))
            subprocess.run(["java", "-m", "jdk.compiler/com.sun.tools.javac.Main",
                            "-d", temp, *files], check=True)
            subprocess.run(["java", "-ea", "-cp", temp, feed + ".Check"], check=True)
