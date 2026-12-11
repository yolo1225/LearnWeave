from pathlib import Path
import tempfile
import unittest
import yaml
from fastapi import HTTPException
from app.config import Settings
from app.runtime_config import RuntimeConfig, EmbeddingChange


class RuntimeConfigTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.path = Path(self.temp.name) / 'local.yaml'
        data = yaml.safe_load(Path('config/application.example.yaml').read_text(encoding='utf-8'))
        data['server']['serviceToken'] = 'x' * 32
        data['embedding']['model'] = 'old-model'
        data['embedding']['apiKey'] = 'sentinel-secret'
        self.path.write_text(yaml.safe_dump(data), encoding='utf-8')
        self.runtime = RuntimeConfig(Settings.load(self.path), self.path)

    def change(self, **kwargs):
        return EmbeddingChange(**({'expectedVersion': self.runtime.view()['version'],
            'model': 'new-model', 'dimensions': 512, 'batchSize': 5,
            'maxInputTokens': 2048, 'externalProcessingAllowed': True} | kwargs))

    def test_save_preserves_key_active_space_and_requires_restart(self):
        result = self.runtime.save(self.change())
        self.assertTrue(result['restartRequired'])
        self.assertEqual(result['activeModel'], 'old-model')
        self.assertEqual(result['model'], 'new-model')
        self.assertNotIn('sentinel-secret', str(result))
        persisted = Settings.load(self.path)
        self.assertEqual(persisted.data['embedding']['apiKey'], 'sentinel-secret')
        self.assertNotEqual(persisted.profile, self.runtime.active.profile)
        self.assertFalse(RuntimeConfig(persisted, self.path).view()['restartRequired'])

    def test_stale_write_and_invalid_limit_preserve_file(self):
        original = self.path.read_bytes()
        for change, status in [(self.change(expectedVersion='0'*64), 409),
                               (self.change(maxInputTokens=1), 422)]:
            with self.assertRaises(HTTPException) as failure:
                self.runtime.save(change)
            self.assertEqual(failure.exception.status_code, status)
            self.assertEqual(self.path.read_bytes(), original)

    def test_key_rotation_is_not_returned(self):
        result = self.runtime.save(self.change(apiKey='new-secret'))
        self.assertTrue(result['apiKeyConfigured'])
        self.assertNotIn('new-secret', str(result))
        self.assertEqual(Settings.load(self.path).data['embedding']['apiKey'], 'new-secret')

    def test_missing_runtime_path_fails_explicitly(self):
        with self.assertRaises(HTTPException) as failure:
            RuntimeConfig(self.runtime.active, None).view()
        self.assertEqual(failure.exception.status_code, 503)
