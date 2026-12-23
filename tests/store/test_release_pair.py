import pathlib
import tempfile
import unittest
import zipfile
from release_pair import pair_sources, signed_receipt, version_from_gradle

SOURCE = "1" * 40
TREE = "2" * 40
SIGNER = "3" * 64
INFO = dict(source=SOURCE, tree=TREE, version="5.4.22", version_code=162)


class ReleasePairChecks(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        root = pathlib.Path(self.temp.name)
        self.paths = dict(full=root / "full.apk", se_apk=root / "se.apk", se_aab=root / "se.aab")
        for k, path in self.paths.items():
            self.write(k)
        self.hashes = pair_sources(INFO, self.paths, signed=True)
        self.provenance = f"source={SOURCE}\ntree={TREE}\nci=123/1\nevidence={'4'*64}\nsigner={SIGNER}\n"
        self.migration = ("PASS: exact signed Full 5.4.22 and SE 5.4.21-to-5.4.22 migrate; synthetic\n"
                          f"full_apk_sha256={self.hashes['full']}\nold_se_apk_sha256={'5'*64}\n"
                          f"tested_new_se_apk_sha256={self.hashes['se_apk']}\nsigner_sha256={SIGNER}\n")

    def tearDown(self): self.temp.cleanup()

    def write(self, key, revision=SOURCE, config=b'synthetic matching configuration'):
        bundle = key == "se_aab"; path = self.paths[key]
        with zipfile.ZipFile(path, 'w') as archive:
            archive.writestr(("base/root/" if bundle else "")+"META-INF/version-control-info.textproto",
                             f'repositories {{\n  system: GIT\n  revision: "{revision}"\n}}\n')
            if config is not None:
                archive.writestr(("base/" if bundle else "")+"assets/rak_provider_config.json", config)
            archive.writestr("synthetic-only", key)

    def test_one_version(self):
        self.assertEqual(version_from_gradle("defaultConfig { versionCode 162; versionName '5.4.22' }"), ('5.4.22', 162))
        for bad in ("versionCode 162", "versionCode 162; versionName '5.4.22'; versionCode 163", "versionCode 162; versionName 'latest'"):
            with self.assertRaises(ValueError): version_from_gradle(bad)

    def test_all_artifacts_required(self):
        with self.assertRaises(ValueError): pair_sources(INFO, dict(full=self.paths['full'], se_apk=self.paths['se_apk']))
        self.paths['se_aab'].unlink()
        with self.assertRaises(ValueError): pair_sources(INFO, self.paths)

    def test_mismatched_commit_or_provider_config(self):
        self.write('se_apk', revision='6'*40)
        with self.assertRaises(ValueError): pair_sources(INFO, self.paths)
        self.write('se_apk', config=b'different')
        with self.assertRaises(ValueError): pair_sources(INFO, self.paths)
        self.write('se_apk', config=None)
        with self.assertRaises(ValueError): pair_sources(INFO, self.paths, signed=True)

    def test_same_file_is_not_both_variants(self):
        self.paths['se_apk'] = self.paths['full']
        with self.assertRaises(ValueError): pair_sources(INFO, self.paths)

    def test_actual_signed_receipt_fields(self):
        signed_receipt(INFO,self.hashes,SIGNER,self.provenance,self.migration)
        for mutation in (self.migration.replace(self.hashes['full'],'7'*64), self.migration.replace(self.hashes['se_apk'],'7'*64),
                         self.migration.replace(SIGNER,'7'*64), self.migration.replace('5.4.21-to-5.4.22','5.4.22-to-5.4.22'),
                         self.migration.replace('PASS:','not verified:'), self.migration+'full_apk_sha256='+self.hashes['full']+'\n'):
            with self.assertRaises(ValueError): signed_receipt(INFO,self.hashes,SIGNER,self.provenance,mutation)
        with self.assertRaises(ValueError): signed_receipt(INFO,self.hashes,SIGNER,self.provenance.replace(SOURCE,'7'*40),self.migration)


if __name__ == '__main__': unittest.main()
