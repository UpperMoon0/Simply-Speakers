import json
import tempfile
import unittest
from pathlib import Path, PureWindowsPath
from unittest.mock import patch
import forge_1122_sources as port

class Forge1122GenerationTests(unittest.TestCase):
    def test_legacy_viewport_query_has_lwjgl2_capacity(self):
        source = port.ROOT / "shared/client-preview/src/main/java/com/nstut/simplyspeakers/client/ZonePreviewRenderer.java"
        renderer = port.convert(source.read_text(encoding="utf-8"), source.name)
        self.assertIn("GL11.glGetInteger(GL11.GL_VIEWPORT, viewport)", renderer)
        self.assertIn("viewport = BufferUtils.createIntBuffer(16)", renderer)

    def test_generated_dependency_floors_follow_root_properties(self):
        with tempfile.TemporaryDirectory() as tmp:
            output=Path(tmp)
            port.generate(output)
            generated=(output/'com/nstut/simplyspeakers/forge/SimplySpeakersForge.java').read_text(encoding='utf-8')
            properties=port.dependency_properties()
            self.assertIn('dependencies="required-after:openui_mc@['+properties['openui_version']+',);required-after:packetweave@['+properties['packetweave_version']+',)"',generated)
            self.assertNotIn('@OPENUI_MIN@',generated)
            self.assertNotIn('@PACKETWEAVE_MIN@',generated)
            with patch.object(port,'dependency_properties',return_value={**properties,'openui_version':'9.8.7','packetweave_version':'6.5.4'}):
                port.generate(output)
            generated=(output/'com/nstut/simplyspeakers/forge/SimplySpeakersForge.java').read_text(encoding='utf-8')
            self.assertIn('required-after:openui_mc@[9.8.7,);required-after:packetweave@[6.5.4,)',generated)
    def test_train_backport_preserves_legacy_world_lookup_and_handheld_codec(self):
        with tempfile.TemporaryDirectory() as tmp:
            port.generate(Path(tmp))
            src = Path(tmp) / 'com/nstut/simplyspeakers'
            routing = (src / 'portable/MountedSpeakers.java').read_text(encoding='utf-8')
            self.assertIn('level.isBlockLoaded(pos) ? level.getTileEntity(pos) : null', routing)
            self.assertFalse((src / 'portable/MountedBlockData.java').exists())
            self.assertFalse((src / 'compat/create').exists())
            packet = (src / 'network/OpenPortableSpeakerPacketS2C.java').read_text(encoding='utf-8')
            self.assertNotIn('buffer.readNbt(', packet)
            self.assertNotIn('buffer.writeNbt(', packet)
            self.assertIn('kind = MAIN;', packet)

    def test_download_readiness_report_uses_native_chat_packet(self):
        source=port.ROOT/'shared/runtime-verification/src/main/java/com/nstut/simplyspeakers/client/LiveDownloadClientProbe.java'
        generated=port.convert(source.read_text(encoding='utf-8'),source.name)
        self.assertIn('client.getConnection().sendPacket(new net.minecraft.network.play.client.CPacketChatMessage',generated)
        self.assertIn('"/" + ("simplyspeakers_verify_download " + audioId)',generated)
        self.assertNotIn('.sendCommand(',generated)

    def test_wire_registry_preserves_every_packet(self):
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/network/PacketRegistries.java'
        before=source.read_text();after=port.convert(before,source.name)
        self.assertEqual(before.count('CHANNEL.register('),after.count('CHANNEL.register('))
        self.assertGreaterEqual(after.count('CHANNEL.register('),32)
        self.assertIn('LegacyChannel.create',after)
        self.assertNotIn('architectury',after)
    def test_security_gates_survive_native_translation(self):
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/network/SpeakerPacketSecurity.java'
        text=port.convert(source.read_text(),source.name)
        for marker in ['MAX_INTERACT_DISTANCE_SQR','isBlockLoaded(pos)','isBlockModifiable(player, pos)','SpeakerPermissions.canControl','SpeakerPermissions.canManage','AudioOwnership.isOwnedBy','StreamTracks.isRemoteStreamUrlAllowed','PortableSpeakerManager.resolve']:
            self.assertIn(marker,text)
        self.assertNotIn('player.level()',text)
        self.assertNotIn('dev.architectury',text)
    def test_controller_keeps_permission_rechecks(self):
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/blocks/entities/RedstoneControllerBlockEntity.java'
        text=port.convert(source.read_text(),source.name)
        self.assertIn('SpeakerPermissions.canControl(state, actor, false)',text)
        self.assertIn('public void update()',text)
        self.assertIn('awaitingFirstObservation',text)
        self.assertIn('tag.setString("Owner", owner.toString())',text)
    def test_portable_item_preserves_identity_and_native_use(self):
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/items/PortableSpeakerItem.java'
        text=port.convert(source.read_text(),source.name)
        self.assertIn('onItemRightClick',text)
        self.assertIn('setMaxStackSize(1)',text)
        self.assertIn('tag.removeTag(LINK)',text)
        self.assertIn('PortableSpeakerManager.open',text)
    def test_native_lifecycle_does_not_resume_on_early_sound_event(self):
        root=port.ROOT/'forge-1.12.2/src/main/java/com/nstut/simplyspeakers'
        client=(root/'client/LegacyClient.java').read_text()
        transformer=(root/'forge/AudioTransformer.java').read_text()
        self.assertNotIn('SoundLoadEvent',client)
        self.assertIn('contextReady(boolean ready)',client)
        self.assertIn('LegacySoundContext.ready(ready',client)
        self.assertIn('field_148617_f',transformer)
        self.assertIn('func_148613_b',transformer)
        self.assertIn('!patched[0] || (!patched[1]',transformer)
    def test_native_controller_unload_and_identity_guards(self):
        root=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/blocks/entities'
        tile=port.convert((root/'RedstoneControllerBlockEntity.java').read_text(),'RedstoneControllerBlockEntity.java')
        self.assertIn('void onChunkUnload()',tile)
        self.assertIn('void retiredFromWorld() { awaitingFirstObservation = true; pulseSignal = 0; }',tile)
        hook=tile[tile.index('void onChunkUnload()'):tile.index('boolean coordinatorEligible()')]
        self.assertIn('ControllerCoordinator.remove(this)',hook)
        self.assertIn('super.onChunkUnload()',hook)
        self.assertNotIn('invalidate()',hook)
        coordinator=port.convert((root/'ControllerCoordinator.java').read_text(),'ControllerCoordinator.java')
        self.assertIn('LegacyControllerLifecycle.isCurrent(c)',coordinator)
        self.assertIn('pulses.values().forEach(list -> list.removeIf(c -> !controllers.contains(c)))',coordinator)
    def test_audio_gate_starts_closed_and_checks_real_context(self):
        root=port.ROOT/'forge-1.12.2/src/main/java/com/nstut/simplyspeakers'
        helper=(root/'compat/LegacySoundContext.java').read_text()
        self.assertIn('AL::isCreated',helper)
        self.assertIn('AL::getContext',helper)
        self.assertIn('ALC10::alcGetCurrentContext',helper)
        self.assertIn('owned != null && owned.equals(current.get())',helper)
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/client/ClientAudioPlayer.java'
        self.assertIn('LegacySoundContext.newSuspendedGate()',port.convert(source.read_text(),source.name))
    def test_gradle_5_inputs_and_exact_native_module_dependencies(self):
        text=(port.ROOT/'forge-1.12.2/build.gradle').read_text()
        self.assertNotIn('inputs.dirs',text)
        self.assertNotIn('fg.deobf(files(',text)
        self.assertIn('fg.deobf(openuiModule)',text)
        self.assertIn('fg.deobf(packetweaveModule)',text)
        shared=(port.ROOT/'gradle/port-local-dependencies.gradle').read_text()
        self.assertIn('descriptor.includeGroup(groupName)',shared)
        self.assertIn('MavenArtifactRepository',shared)
        self.assertIn('IvyArtifactRepository',shared)
        self.assertIn('descriptor.excludeGroup(groupName)',shared)
        self.assertIn("moduleName+'-pinned.jar'",shared)
    def test_native_acceptance_hooks_are_explicitly_opt_in(self):
        root=port.ROOT/'forge-1.12.2/src/main/java/com/nstut/simplyspeakers'
        client=(root/'client/LegacyClient.java').read_text()
        server=(root/'forge/SimplySpeakersForge.java').read_text()
        guard='if(Boolean.getBoolean("simplyspeakers.legacyRuntimeAcceptance"))'
        self.assertIn(guard+'LegacyClientRuntimeAcceptance.tick(mc)',client)
        self.assertIn(guard+'com.nstut.simplyspeakers.testing.LegacyRuntimeAcceptance.tick(server)',server)
        build=(port.ROOT/'forge-1.12.2/build.gradle').read_text()
        self.assertIn("property 'fml.coreMods.load','com.nstut.simplyspeakers.forge.AudioLoadingPlugin'",build)
        self.assertIn("property 'simplyspeakers.legacyRuntimeServer','127.0.0.1:25576'",build)
        self.assertIn('child minecraft.runs.client',build)
        self.assertIn('child minecraft.runs.server',build)
        self.assertIn("maxHeapSize='768m'",build)
        pause_guard='if(Boolean.getBoolean("simplyspeakers.gamePauseAcceptance"))'
        self.assertIn(pause_guard+'GamePauseClientProbe.tick(mc)',client)
        self.assertLess(client.index('if(previousWorld!=mc.world)'),client.index('ClientAudioPlayer.setGamePaused('))
        self.assertIn(pause_guard+'com.nstut.simplyspeakers.testing.GamePauseServerProbe.tick(server)',server)
        for task in ('legacyRuntimeClient','legacyRuntimeServer','gamePauseAcceptance','playerUiAudit'):
            block=build.split(task+' {',1)[1].split('\n        }',1)[0]
            self.assertIn('forceExit false',block)
        self.assertEqual(4,build.count('forceExit false'))

    def test_native_server_console_forwarding_is_scoped_and_lazy(self):
        build=(port.ROOT/'forge-1.12.2/build.gradle').read_text()
        block=build.split('tasks.withType(JavaExec).configureEach {',1)[1].split('\n}',1)[0]
        self.assertIn("if(name == 'runLegacyRuntimeServer') standardInput = System.in",block)
        self.assertEqual(1,build.count('standardInput = System.in'))
        self.assertNotIn('runLegacyRuntimeClient',block)
        self.assertNotIn('ignoreExitValue',block)

    def test_native_merge_uses_official_timestamped_config_without_access_changes(self):
        helper=(port.ROOT/'gradle/forge-1122-merge.gradle').read_text()
        self.assertIn("artifact.version != '1.12.2'",helper)
        self.assertIn("artifact.name != 'joined'",helper)
        self.assertIn("net.minecraft:joined:1.12.2-20200226.224830",helper)
        self.assertIn('repositories.addFirst(repository)',helper)
        self.assertIn('implements ArtifactProvider<ArtifactIdentifier>',helper)
        self.assertNotIn('extends BaseRepo',helper)
        self.assertIn('merged == null || !merged.isFile()',helper)
        self.assertIn("throw new GradleException('Pinned Forge 1.12 MCP merge did not resolve",helper)
        self.assertIn("tasks.register('verifyPinnedMergeRepository')",helper)
        self.assertIn('dependsOn verifyPinnedMergeRepository',helper)
        self.assertIn("tasks.named('check').configure",helper)
        self.assertNotIn('tasks.matching',helper)
        identity=(port.ROOT/'gradle/forge-1122-merge-cache.cfg').read_text()
        self.assertTrue(all(not line.strip() or line.startswith('#') for line in identity.splitlines()))
        build=(port.ROOT/'forge-1.12.2/build.gradle').read_text()
        self.assertIn("apply from:'../gradle/forge-1122-merge.gradle'",build)

    def test_native_resources_only_available_ingredients(self):
        with tempfile.TemporaryDirectory() as tmp:
            port.resources(Path(tmp))
            root=Path(tmp)/'assets/simplyspeakers'
            self.assertFalse((Path(tmp)/'data').exists())
            self.assertFalse((root/'items').exists())
            values={path.stem:json.loads(path.read_text()) for path in (root/'recipes').glob('*.json')}
            self.assertEqual(values['audio_circuit']['key']['C']['item'],'minecraft:gold_ingot')
            self.assertEqual(values['audio_circuit']['key']['A']['item'],'minecraft:quartz')
            self.assertEqual(values['proxy_speaker']['key']['P'],{'item':'minecraft:planks','data':32767})
            self.assertEqual(values['portable_speaker']['key']['N']['item'],'minecraft:noteblock')
            self.assertNotIn('guide_book',values)
            self.assertTrue((root/'lang/en_us.lang').exists())
            self.assertIn('tile.simplyspeakers.speaker.name=',(root/'lang/en_us.lang').read_text())
    def test_resource_dispatch_uses_platform_neutral_relative_names(self):
        original=Path.relative_to
        def windows_relative(path,*args,**kwargs):return PureWindowsPath(original(path,*args,**kwargs))
        with tempfile.TemporaryDirectory() as directory:
            output=Path(directory)
            with patch.object(Path,'relative_to',windows_relative):port.resources(output)
            self.assertTrue((output/'assets/simplyspeakers/recipes/speaker.json').is_file())
            self.assertTrue((output/'assets/simplyspeakers/lang/en_us.lang').is_file())
            self.assertFalse((output/'data').exists())
            variants=json.loads((output/'assets/simplyspeakers/blockstates/speaker.json').read_text())['variants']
            self.assertEqual('simplyspeakers:speaker',variants['facing=north,powered=false']['model'])

    def test_native_empty_model_arrays_fail_closed(self):
        import port_resources
        with self.assertRaisesRegex(ValueError,'Empty legacy blockstate model array'):port_resources.legacy_variant_model([])

    def test_native_blockstate_models_resolve_without_double_prefix(self):
        import port_resources
        with tempfile.TemporaryDirectory() as tmp:
            port.resources(Path(tmp))
            root=Path(tmp)/'assets/simplyspeakers'
            for block in ('speaker','proxy_speaker','redstone_controller'):
                variants=json.loads((root/'blockstates'/(block+'.json')).read_text())['variants']
                self.assertEqual(8,len(variants))
                for key,variant in variants.items():
                    self.assertEqual(sorted(key.split(',')),key.split(','))
                    self.assertEqual('simplyspeakers:'+block,variant['model'])
                    self.assertTrue((root/'models/block'/(block+'.json')).is_file())
        weighted=[{'model':'demo:block/a','y':90,'weight':2,'uvlock':True},{'model':'demo:b'}]
        converted=port_resources.legacy_variant_model(weighted)
        self.assertEqual('demo:a',converted[0]['model'])
        self.assertEqual('demo:b',converted[1]['model'])
        self.assertEqual({'y':90,'weight':2,'uvlock':True},{k:v for k,v in converted[0].items() if k!='model'})
        self.assertEqual('demo:block/a',weighted[0]['model'])
        for malformed in (None,1,{'model':False}):
            with self.assertRaises(ValueError):port_resources.legacy_variant_model(malformed)

    def test_tile_registration_waits_until_position_is_attached(self):
        root=port.ROOT/'forge-1.12.2/src/main/java/com/nstut/simplyspeakers'
        base=(root/'compat/LegacyBlockEntity.java').read_text()
        self.assertNotIn('void setWorld(',base)
        self.assertIn('super.writeToNBT(tag)',base)
        for name in ['Speaker','ProxySpeaker','RedstoneController']:
            path=port.ROOT/f'common-1.20.1/src/main/java/com/nstut/simplyspeakers/blocks/entities/{name}BlockEntity.java'
            text=port.convert(path.read_text(),path.name)
            self.assertIn('public void update()',text)
            self.assertIn('super.saveAdditional(tag)',text)
            self.assertNotIn('void setWorld(',text)
    def test_escape_routes_through_controller_save_after_modal_handling(self):
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/client/ui/SimplySpeakersUiScreen.java'
        text=port.convert(source.read_text(),source.name)
        self.assertIn('protected void keyTyped(char character, int scanCode)',text)
        self.assertIn('Keyboard.KEY_ESCAPE',text)
        self.assertLess(text.index('uiRuntime().keyPressed(256'),text.index('onClose();'))
        controller=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/client/screens/RedstoneControllerScreen.java'
        self.assertIn('if (fetched && !saveConfiguration()) return;',port.convert(controller.read_text(),controller.name))
    def test_mapping_keeps_owned_record_methods_and_gui_packages(self):
        text=port.convert('import com.nstut.simplyspeakers.client.screens.SpeakerScreen; target.level(); pose.position(); thread.isAlive(); snapshot.dimension(); client.screen;', 'Fixture.java')
        self.assertIn('client.screens.SpeakerScreen',text)
        self.assertIn('target.level()',text)
        self.assertIn('pose.position()',text)
        self.assertIn('thread.isAlive()',text)
        self.assertIn('snapshot.dimension()',text)
        self.assertIn('client.currentScreen',text)
    def test_java_identifier_mapping_preserves_namespace_literals_and_comments(self):
        text=port.convert('minecraft.level; net.minecraft.client.Minecraft; "minecraft:overworld/net_"; "minecraft.foo"; /* minecraft */', 'Fixture.java')
        self.assertIn('mc.world',text)
        self.assertIn('"minecraft:overworld/net_"',text)
        self.assertIn('"minecraft.foo"',text)
        self.assertIn('/* minecraft */',text)
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/speakers/ServerSpeakerRegistry.java'
        generated=port.convert(source.read_text(),source.name)
        self.assertNotIn('"mc:',generated)
        self.assertIn('"minecraft:overworld/net_"',generated)
    def test_split_uuid_nbt_is_not_misclassified_as_migration(self):
        source=port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/blocks/entities/SpeakerBlockEntity.java'
        generated=port.convert(source.read_text(),source.name)
        self.assertIn('!tag.hasUniqueId(NBT_INTERNAL_ID) && !tag.hasKey(NBT_INTERNAL_ID)',generated)
    def test_packet_handlers_reuse_shared_lazy_client_boundary(self):
        for source in (port.ROOT/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/network').glob('*PacketS2C.java'):
            generated=port.convert(source.read_text(),source.name)
            outer,nested=generated.split('private static final class ClientHandler',1)
            self.assertIn('.get().isClient()',outer)
            self.assertNotIn('private static final DeferredTaskQueue',outer)
            self.assertNotIn('matchesScreen(PlaylistSyncPacketS2C pkt, SpeakerScreen screen)',outer)
    def test_native_channel_checks_direction_and_bounds(self):
        text=(port.ROOT/'forge-1.12.2/src/main/java/com/nstut/simplyspeakers/compat/LegacyChannel.java').read_text()
        self.assertIn('SimpleNetworkWrapper',text)
        self.assertIn('codec.c2s!=c2s',text)
        self.assertIn('MAX_BYTES',text)
        self.assertIn('Trailing packet data',text)
        self.assertIn('getServerWorld().addScheduledTask',text)

if __name__=='__main__':unittest.main()
