package com.nstut.simplyspeakers.testing;

import com.nstut.simplyspeakers.SimplySpeakers;
import com.nstut.simplyspeakers.SpeakerState;
import com.nstut.simplyspeakers.audio.AudioFileMetadata;
import com.nstut.simplyspeakers.blocks.BlockRegistries;
import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity;
import com.nstut.simplyspeakers.playlist.RepeatMode;
import com.nstut.simplyspeakers.speakers.ServerSpeakerControlService;
import com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry;
import java.io.ByteArrayInputStream;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** Opt-in disposable native integrated-player fixture. */
public final class GamePauseServerProbe {
    public static final String ID="__simplyspeakers_game_pause";
    public static final String USER="SSPauseClient";
    public static final String PROPERTY="simplyspeakers.gamePauseAcceptance";
    public static final int FIRST_SECONDS=12;
    private static final float VBR_SECONDS=297216f/22050f;
    public static volatile float firstDuration=FIRST_SECONDS;
    private static String key, first, second;
    private static BlockPos pos, powerPos;
    private static ProxySpeakerBlockEntity proxy;
    public static volatile boolean decreaseProxyVolume;
    public static volatile boolean startStandaloneLoop;
    private static boolean standaloneStarted;
    public static final int EDGE_SECONDS=8;
    private static boolean volumeChanged;
    private static WorldServer world;
    private static int warmup, trackOrdinal;
    private static String previousAudioId;
    public static volatile Snapshot sample;
    public static final class Snapshot {
        public final long tick; public final float elapsed; public final int generation, trackOrdinal;
        public final String audioId, firstId, secondId; public final BlockPos position; public final float proxyVolume;
        Snapshot(long tick, float elapsed, int generation, String audioId, String firstId, String secondId, BlockPos position, float proxyVolume, int trackOrdinal) {
            this.tick=tick;this.elapsed=elapsed;this.generation=generation;this.audioId=audioId;this.firstId=firstId;this.secondId=secondId;this.position=position;this.proxyVolume=proxyVolume;this.trackOrdinal=trackOrdinal;
        }
    }
    private GamePauseServerProbe() {}
    public static boolean enabled(){return Boolean.getBoolean(PROPERTY);}
    public static boolean edges(){return enabled()&&Boolean.getBoolean("simplyspeakers.gamePauseEdges");}
    public static void tick(MinecraftServer server) {
        if(!enabled())return;
        if(server.isDedicatedServer())throw new IllegalStateException("Pause fixture requires disposable integrated server");
        if(world==null){
            EntityPlayerMP player=server.getPlayerList().getPlayerByUsername(USER);
            if(player==null||++warmup<20)return;
            world=player.getServerWorld();pos=player.getPosition().add(2,1,0);
            try {
                require(world.setBlockState(pos,BlockRegistries.SPEAKER.get().getDefaultState(),3),"speaker placement");
                SpeakerBlockEntity speaker=(SpeakerBlockEntity)world.getTileEntity(pos);
                speaker.setSpeakerId(ID);key=speaker.getFullStateKey();
                BlockPos proxyPos=pos.add(1,0,0);
                require(world.setBlockState(proxyPos,BlockRegistries.PROXY_SPEAKER.get().getDefaultState(),3),"proxy placement");
                proxy=(ProxySpeakerBlockEntity)world.getTileEntity(proxyPos); proxy.setSpeakerId(ID);
                String fixture=System.getProperty("simplyspeakers.gamePauseVbrFixture", "");
                boolean vbr=!fixture.isEmpty();firstDuration=edges()?EDGE_SECONDS:vbr?VBR_SECONDS:FIRST_SECONDS;
                AudioFileMetadata a;
                if(edges()){
                    require(com.nstut.simplyspeakers.Config.isRemoteStreamingAllowed(),"isolated fixture must explicitly enable standard remote policy");
                    a=new AudioFileMetadata(GamePauseHttpFixture.URL,"pause-edge-remote.wav");
                }else{
                    try(java.io.InputStream input=vbr?new java.io.FileInputStream(fixture):new ByteArrayInputStream(WaveFixture.tone(FIRST_SECONDS))){
                        a=SimplySpeakers.getAudioFileManager().saveFile(input,vbr?"pause-native-a.mp3":"pause-native-a.wav",player.getUniqueID().toString());
                    }
                    require(Math.abs(a.getDurationSeconds()-firstDuration)<.01,"manifest A duration");
                }
                int bSeconds=edges()?EDGE_SECONDS:16;
                AudioFileMetadata b=SimplySpeakers.getAudioFileManager().saveFile(new ByteArrayInputStream(WaveFixture.tone(bSeconds)),"pause-native-b.wav",player.getUniqueID().toString());
                require(Math.abs(b.getDurationSeconds()-bSeconds)<.01,"manifest B duration");
                first=a.getUuid();second=b.getUuid();
                SpeakerState state=ServerSpeakerRegistry.getSpeakerStateByFullKey(key);
                state.setOwnerUuid(player.getUniqueID()); state.setAudioId(first);state.setAudioFilename(a.getOriginalFilename());state.setMaxRange(64);state.setMaxVolume(.2f);
                state.getPlaylist().add(first,a.getOriginalFilename());state.getPlaylist().add(second,b.getOriginalFilename());state.getPlaylist().setCurrentIndex(0);state.getPlaylist().setRepeatMode(edges()?RepeatMode.PLAYLIST:RepeatMode.NONE);state.setPlaylistSourceActive(true);
                ServerSpeakerRegistry.updateSpeakerStateByFullKey(key,state);
                BlockPos controllerPos=pos.add(0,0,2);powerPos=controllerPos.add(0,0,1);
                require(world.setBlockState(controllerPos,BlockRegistries.REDSTONE_CONTROLLER.get().getDefaultState(),3),"controller placement");
                require(world.setBlockState(powerPos,net.minecraft.init.Blocks.REDSTONE_BLOCK.getDefaultState(),3),"controller power");
                com.nstut.simplyspeakers.blocks.entities.RedstoneControllerBlockEntity controller=(com.nstut.simplyspeakers.blocks.entities.RedstoneControllerBlockEntity)world.getTileEntity(controllerPos);
                require(controller.configure(player,ID,true,proxyPos,com.nstut.simplyspeakers.control.ControllerAction.VOLUME,"",false,.8f),"native proxy controller configuration");
                require(ServerSpeakerControlService.play(server,world,key),"initial playback");speaker.updateEmitterSnapshot();
                System.out.println("SS_GAMEPAUSE_SETUP vbr="+vbr+" manifestA="+a.getDurationSeconds()+" manifestB="+b.getDurationSeconds()+" source="+key);
            }catch(Exception e){throw new IllegalStateException("SS_GAMEPAUSE_SETUP_FAIL",e);}
        }
        if(decreaseProxyVolume&&!volumeChanged){volumeChanged=true;world.setBlockToAir(powerPos);}
        SpeakerState state=ServerSpeakerRegistry.getSpeakerStateByFullKey(key);
        if(edges()&&startStandaloneLoop&&!standaloneStarted){
            standaloneStarted=true;state.setPlaylistSourceActive(false);state.setLooping(true);state.setAudioId(second);state.setAudioFilename("pause-native-b.wav");
            require(state.isPlaybackLooping(),"standalone decoder loop not configured");
            require(ServerSpeakerControlService.restart(server,world,key),"standalone loop restart");
        }
        long tick=world.getTotalWorldTime();
        if(!java.util.Objects.equals(previousAudioId,state.getAudioId())){previousAudioId=state.getAudioId();trackOrdinal++;}
        sample=new Snapshot(tick,state.getPlaybackPositionSeconds(tick),state.getPlaybackSessionGeneration(),state.getAudioId(),first,second,pos,proxy.getEffectiveVolume(),trackOrdinal);
    }
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
}
