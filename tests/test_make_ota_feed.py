"""Unit tests for tools/Make-OtaFeed.py and Updater Utils.isCompatible() rules."""
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

spec = importlib.util.spec_from_file_location(
    "make_ota_feed", Path(__file__).resolve().parents[1] / "tools" / "Make-OtaFeed.py"
)
feed = importlib.util.module_from_spec(spec)
spec.loader.exec_module(feed)


def updater_is_compatible(entry, current_version, current_timestamp, current_romtype):
    """Exact mirror of org.lineageos.updater.misc.Utils.isCompatible()."""
    if entry["version"] < current_version:
        return False
    if entry["datetime"] <= current_timestamp:
        return False
    if entry["romtype"].lower() != current_romtype.lower():
        return False
    return True


def make_fake_ota(directory, filename, timestamp):
    pkg = Path(directory) / filename
    cert = Path(directory) / "testkey.x509.pem"
    cert.write_bytes(b"FAKE-CERT")
    meta = (
        "ota-type=AB\n"
        "pre-device=OnePlus6T|fajita\n"
        "post-sdk-level=35\n"
        f"post-timestamp={timestamp}\n"
    )
    with ZipFile(pkg, "w") as zf:
        zf.writestr("META-INF/com/android/otacert", b"FAKE-CERT")
        zf.writestr("META-INF/com/android/metadata", meta)
        zf.writestr("payload.bin", b"CrAU" + b"\x00" * 32)
    return pkg, cert


class MakeOtaFeedTests(unittest.TestCase):
    def test_mintglitchos_feed_and_legacy_bridge_compatibility(self):
        with tempfile.TemporaryDirectory() as tmp:
            pkg, cert = make_fake_ota(tmp, "MintGlitchOS-2.0.0-20261223_101957-fajita.zip", 1798018692)
            with patch.object(feed, "fingerprint", return_value="ab" * 32):
                out = feed.make_feed(pkg, cert, "cfifBOOM/glitchOS", "fajita-v2.0.0", legacy_bridge=True)

        entries = out["response"]
        self.assertEqual(len(entries), 2)
        self.assertEqual(entries[0]["version"], "2.0.0")
        self.assertEqual(entries[0]["romtype"], "MintGlitchOS")
        self.assertEqual(entries[1]["version"], "22.2")
        self.assertEqual(entries[1]["romtype"], "unofficial")
        self.assertEqual(entries[0]["id"], entries[1]["id"])
        self.assertEqual(entries[0]["url"], entries[1]["url"])

        # glitchOS 1.0.0 (22.2 / UNOFFICIAL) gets exactly the legacy bridge entry
        for100 = [e for e in entries if updater_is_compatible(e, "22.2", 1796778935, "UNOFFICIAL")]
        self.assertEqual(len(for100), 1)
        self.assertEqual(for100[0]["romtype"], "unofficial")

        # MintGlitchOS 1.4.0 (1.4.0 / MintGlitchOS) gets exactly the 2.0.0 MintGlitchOS entry
        for140 = [e for e in entries if updater_is_compatible(e, "1.4.0", 1797611398, "MintGlitchOS")]
        self.assertEqual(len(for140), 1)
        self.assertEqual(for140[0]["version"], "2.0.0")
        self.assertEqual(for140[0]["romtype"], "MintGlitchOS")

        # MintGlitchOS 2.0.0 (2.0.0 / MintGlitchOS) is up-to-date and never sees 22.2
        for200 = [e for e in entries if updater_is_compatible(e, "2.0.0", 1798018692, "MintGlitchOS")]
        self.assertEqual(for200, [])

    def test_future_201_feed_updates_200_cleanly(self):
        with tempfile.TemporaryDirectory() as tmp:
            pkg, cert = make_fake_ota(tmp, "MintGlitchOS-2.0.1-20270105_120000-fajita.zip", 1799150400)
            with patch.object(feed, "fingerprint", return_value="ab" * 32):
                out = feed.make_feed(pkg, cert, "cfifBOOM/glitchOS", "fajita-v2.0.1", legacy_bridge=False)

        entries = out["response"]
        self.assertEqual(len(entries), 1)
        for200 = [e for e in entries if updater_is_compatible(e, "2.0.0", 1798018692, "MintGlitchOS")]
        self.assertEqual(len(for200), 1)
        self.assertEqual(for200[0]["version"], "2.0.1")

    def test_invalid_filename_rejected(self):
        with self.assertRaises(ValueError):
            feed.parse_package_target("random-rom-fajita.zip")


if __name__ == "__main__":
    unittest.main(verbosity=2)
