import tempfile
import unittest
from pathlib import Path
from prepare_release import APPLICATION_ID, read_version, validate_tag, normalize_fingerprint, certificate_from_output, validate_previous


class ReleaseChecksTest(unittest.TestCase):
    fingerprint = "ab" * 32

    def test_tag_must_match_apk_version(self):
        validate_tag("v0.3.0", "0.3.0")
        for tag in ("0.3.0", "v0.2.0", "v0.3.0-beta"):
            with self.assertRaises(ValueError):
                validate_tag(tag, "0.3.0")

    def test_reads_pinned_source_version(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "build.gradle"
            path.write_text("versionCode 3\nversionName '0.3.0'\n")
            self.assertEqual((3, "0.3.0"), read_version(path))
            path.write_text("versionCode 0\nversionName '0.3.0'\n")
            with self.assertRaises(ValueError): read_version(path)

    def test_fingerprint_is_normalized_and_required(self):
        self.assertEqual(self.fingerprint, normalize_fingerprint(":".join(["AB"] * 32)))
        with self.assertRaises(ValueError): normalize_fingerprint("UNCONFIGURED")

    def test_requires_a_single_verified_signer(self):
        line = "Signer #1 certificate SHA-256 digest: " + self.fingerprint
        self.assertEqual(self.fingerprint, certificate_from_output(line))
        for output in ("", line + "\n" + line.replace("#1", "#2")):
            with self.assertRaises(ValueError): certificate_from_output(output)

    def test_update_preserves_identity_and_increases_version_code(self):
        previous = {"applicationId": APPLICATION_ID, "versionCode": 3, "certificateSha256": self.fingerprint}
        validate_previous(previous, 4, self.fingerprint)
        for code in (2, 3):
            with self.assertRaises(ValueError): validate_previous(previous, code, self.fingerprint)
        with self.assertRaises(ValueError): validate_previous(previous, 4, "cd" * 32)
        with self.assertRaises(ValueError): validate_previous({**previous, "applicationId": "another.app"}, 4, self.fingerprint)


if __name__ == "__main__": unittest.main()
