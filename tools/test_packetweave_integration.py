import json
import unittest
import tempfile
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
class PacketWeaveIntegrationTest(unittest.TestCase):
    def test_dependency_is_required_on_both_sides(self):
        for target in ('fabric-1.20.1', 'fabric-1.21.1'):
            data = json.loads((ROOT/target/'src/main/resources/fabric.mod.json').read_text())
            self.assertEqual(data['depends']['packetweave'], '>=0.1.7')
        for target, resource in (
            ('forge-1.20.1', 'src/main/resources/META-INF/mods.toml'),
            ('neoforge-1.21.1', 'src/main/resources/META-INF/neoforge.mods.toml'),
            ('neoforge-26.1.2', 'src/main/templates/META-INF/neoforge.mods.toml')):
            block = (ROOT/target/resource).read_text().split('modId = "packetweave"')[1]
            self.assertIn('side = "BOTH"', block)
            self.assertIn('versionRange = "[0.1.7,)"', block)
    def test_client_download_admission_respects_shared_peer_budget(self):
        for target in ('common-1.20.1', 'common-1.21.1', 'neoforge-26.1.2'):
            with self.subTest(target=target):
                path = ROOT / target / 'src/main/java/com/nstut/simplyspeakers/client/ClientAudioPlayer.java'
                content = path.read_text(encoding='utf-8')
                self.assertIn('MAX_ACTIVE_DOWNLOADS = 2', content)
                self.assertIn('activeDownloads.size() < MAX_ACTIVE_DOWNLOADS', content)
                self.assertIn('busyRetryCounts.merge(process.audioId, 1, Integer::sum)', content)
                self.assertIn('retryDelayMillis(failures)', content)
                self.assertIn('busyRetryCounts.clear()', content)
                reaper = content.split('static {', 1)[1].split('private static final Map<String, List<PlayRequest>> pendingPlays', 1)[0]
                self.assertNotRegex(reaper, r'(?<!ClientAudioPlayer\.)\bpendingPlays\b',
                    'Static reaper must qualify references to later-declared fields (Java forward-reference rule)')

    def test_no_api_is_embedded(self):
        for target in ('fabric-1.20.1', 'forge-1.20.1', 'fabric-1.21.1', 'neoforge-1.21.1', 'neoforge-26.1.2'):
            build = (ROOT/target/'build.gradle').read_text()
            self.assertNotIn("shadowBundle project(':packetweave-api')", build)
            self.assertNotIn("sourceSets.main.java.srcDir('../vendor/packetweave", build)
    def test_writer_and_sender_duplication_removed(self):
        self.assertFalse((ROOT/'common/src/main/java/com/nstut/simplyspeakers/audio/ChunkedFileTransfer.java').exists())
        for target in ('common-1.20.1', 'common-1.21.1', 'neoforge-26.1.2'):
            audio = (ROOT/target/'src/main/java/com/nstut/simplyspeakers/audio/AudioFileManager.java').read_text()
            self.assertNotIn('appendChunk', audio)
            self.assertNotIn('Files.newOutputStream', audio)
            self.assertIn('BoundedFileReceiver', audio)
            packet = (ROOT/target/'src/main/java/com/nstut/simplyspeakers/network/UploadAudioDataPacketC2S.java').read_text()
            self.assertIn('readByteArray(32000)', packet)
            self.assertIn('readVarInt()', packet)
    def test_download_credit_uses_the_loader_sender(self):
        for target in ('common-1.20.1', 'common-1.21.1', 'neoforge-26.1.2'):
            client = (ROOT/target/'src/main/java/com/nstut/simplyspeakers/client/ClientAudioPlayer.java').read_text()
            sender = 'PacketRegistries.CHANNEL' if target == 'common-1.20.1' else 'NetworkManager'
            self.assertIn(sender + '.sendToServer(new com.nstut.simplyspeakers.network.AudioDownloadReceiptPacketC2S(credit, transferId))', client)

    def test_generated_targets_preserve_receipt_codec_and_shared_sender(self):
        import legacy_speaker_sources, forge_1165_sources, forge_1122_sources, modern_speaker_sources
        for generator in (legacy_speaker_sources.generate, forge_1165_sources.generate,
                          forge_1122_sources.generate, modern_speaker_sources.generate):
            with self.subTest(generator=generator.__module__), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                generator(root)
                network = root/'com/nstut/simplyspeakers/network'
                receipt = (network/'AudioDownloadReceiptPacketC2S.java').read_text(encoding='utf-8')
                self.assertIn('transferId', receipt)
                self.assertIn('readLong()', receipt)
                self.assertIn('OutboundTransfers.shared().acknowledge(player,', receipt)
                self.assertIn('AudioDownloadReceiptPacketC2S', (network/'PacketRegistries.java').read_text(encoding='utf-8'))
                chunk = (network/'SendAudioFilePacketS2C.java').read_text(encoding='utf-8')
                self.assertIn('transferId', chunk)
                self.assertIn('readByteArray(com.nstut.packetweave.api.OutboundTransfers.CHUNK_BYTES)', chunk)
                manager = (network.parent/'audio/AudioFileManager.java').read_text(encoding='utf-8')
                self.assertIn('AudioDownloadStatus.forFailure(failure)', manager)
                self.assertIn('SendAudioFilePacketS2C.BUSY', manager)
                client = (root/'com/nstut/simplyspeakers/client/ClientAudioPlayer.java').read_text(encoding='utf-8')
                self.assertIn('OutboundTransfers.shared().start(peer, transactionId,', client)
                self.assertIn('Audio download cancelled before publication', client)
                self.assertIn('process.window.submit(', client)
                self.assertIn('if (client.getConnection() != peer) return;', client)
                self.assertNotIn('context.queue(', receipt)
if __name__ == '__main__': unittest.main()
