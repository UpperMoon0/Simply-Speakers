package com.nstut.simplyspeakers.client;
import com.nstut.simplyspeakers.testing.GamePauseHttpFixture;
import com.nstut.simplyspeakers.testing.GamePauseServerProbe;
import com.nstut.simplyspeakers.testing.GamePauseServerProbe.Snapshot;
import java.lang.reflect.Field;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;

/** Native startup, near-EOF, playlist repeat and standalone decoder-loop witness. */
final class GamePauseEdgeClientProbe {
    private static final String KEY="net_"+GamePauseServerProbe.ID;
    private static final long START=System.nanoTime();
    private static int phase,menuTicks,initialGeneration,source;
    private static long heldSince,loopBytes;
    private static float heldOffset;
    private static Object original;
    private static Snapshot frozen;
    private static GamePauseHttpFixture http;
    private GamePauseEdgeClientProbe(){}
    static void tick(Minecraft mc){
        if(phase==18)return;
        try{
            require(System.nanoTime()-START<210_000_000_000L,"edge fixture timeout phase="+phase);
            if(phase==0){
                if(!(mc.currentScreen instanceof GuiMainMenu)||++menuTicks<20)return;
                http=new GamePauseHttpFixture();phase=1;
                mc.launchIntegratedServer("pause-edge-"+System.nanoTime(),"Disposable pause edges",new WorldSettings(45L,GameType.CREATIVE,false,false,WorldType.FLAT));return;
            }
            http.check();
            if(mc.world==null||mc.player==null||mc.getIntegratedServer()==null)return;
            Snapshot s=GamePauseServerProbe.sample;if(s==null)return;
            ClientAudioPlayer.VerificationSnapshot snap=ClientAudioPlayer.verificationSnapshot(KEY);
            switch(phase){
                case 1:
                    if(http.requests()!=1||resource()==null)return;
                    capture();require(state()==AL10.AL_INITIAL&&snap.decodedBytes()==0,"pending source already activated");
                    require(s.firstId.equals(s.audioId)&&s.trackOrdinal==1,"wrong startup track");initialGeneration=s.generation;
                    pause(mc,2);return;
                case 2:
                    if(!trulyPaused(mc))return;
                    freeze(s);http.releaseFirst();phase=3;return;
                case 3:
                    assertFrozen(mc,s);
                    require(resource()==original&&state()==AL10.AL_INITIAL&&snap.decodedBytes()==0,"pending decoder activated during pause");
                    if(!http.firstResponseSent||System.nanoTime()-heldSince<2_000_000_000L)return;
                    System.out.println("SS_GAMEPAUSE_EDGE_STARTUP_PASS tick="+s.tick+" generation="+s.generation+" alState="+state()+" decodedBytes="+snap.decodedBytes()+" httpResponse=true");
                    resume(mc,4);return;
                case 4:
                    if(trulyPaused(mc)||!snap.playing())return;
                    require(resource()==original&&s.generation==initialGeneration,"startup changed resource or generation");
                    System.out.println("SS_GAMEPAUSE_EDGE_STARTUP_RESUME generation="+s.generation+" decodedBytes="+snap.decodedBytes());
                    phase=5;return;
                case 5:
                    require(s.generation==initialGeneration&&s.firstId.equals(s.audioId),"remote completed before near-EOF witness");
                    if(!(snap.playing()&&queued()>0&&queued()<=1&&AL10.alGetSourcef(source,AL11.AL_SEC_OFFSET)>.1f))return;
                    pause(mc,6);return;
                case 6:
                    if(!trulyPaused(mc))return;
                    freeze(s);require(state()==AL10.AL_PAUSED,"remote source not paused near EOF");phase=7;return;
                case 7:
                    assertHeld(mc,s);
                    if(System.nanoTime()-heldSince<3_000_000_000L)return;
                    System.out.println("SS_GAMEPAUSE_EDGE_REMOTE_EOF_HELD tick="+s.tick+" generation="+s.generation+" offset="+heldOffset+" queued="+queued());
                    resume(mc,8);return;
                case 8:
                    if(s.generation==initialGeneration)return;
                    require(s.generation==initialGeneration+1&&s.secondId.equals(s.audioId)&&s.trackOrdinal==2,"remote EOF advanced wrong track/generation");
                    if(resource()==original||!snap.playing())return;
                    capture();System.out.println("SS_GAMEPAUSE_EDGE_REMOTE_ADVANCE generation="+s.generation+" httpRequests="+http.requests());phase=9;return;
                case 9:
                    require(s.generation==initialGeneration+1&&s.secondId.equals(s.audioId),"local advanced before near-EOF witness");
                    if(!snap.playing()||s.elapsed<GamePauseServerProbe.EDGE_SECONDS-2.2f||queued()>2)return;
                    pause(mc,10);return;
                case 10:
                    if(!trulyPaused(mc))return;
                    freeze(s);require(state()==AL10.AL_PAUSED,"local source not paused near EOF");phase=11;return;
                case 11:
                    assertHeld(mc,s);
                    if(System.nanoTime()-heldSince<3_000_000_000L)return;
                    System.out.println("SS_GAMEPAUSE_EDGE_LOCAL_EOF_HELD tick="+s.tick+" generation="+s.generation+" elapsed="+s.elapsed);
                    resume(mc,12);return;
                case 12:
                    if(s.generation==initialGeneration+1)return;
                    // A remote occurrence advances once and resync renews its EOF report identity once.
                    require(s.generation==initialGeneration+3&&s.firstId.equals(s.audioId)&&s.trackOrdinal==3,"playlist repeat did not wrap exactly once: generation="+s.generation+" ordinal="+s.trackOrdinal);
                    if(resource()==original||!snap.playing()||http.requests()<2)return;
                    capture();System.out.println("SS_GAMEPAUSE_EDGE_REPEAT_PASS generation="+s.generation+" ordinal="+s.trackOrdinal+" httpRequests="+http.requests());
                    GamePauseServerProbe.startStandaloneLoop=true;phase=13;return;
                case 13:
                    if(s.generation==initialGeneration+3)return;
                    require(s.generation==initialGeneration+4&&s.secondId.equals(s.audioId)&&s.trackOrdinal==4,"standalone loop transition changed generation unexpectedly");
                    if(!snap.playing()||resource()==original)return;
                    capture();phase=14;return;
                case 14:
                    require(s.generation==initialGeneration+4&&s.secondId.equals(s.audioId)&&s.trackOrdinal==4,"standalone loop prematurely advanced");
                    if(!snap.playing()||s.elapsed<GamePauseServerProbe.EDGE_SECONDS-2.2f||queued()>2)return;
                    loopBytes=snap.decodedBytes();pause(mc,15);return;
                case 15:
                    if(!trulyPaused(mc))return;
                    freeze(s);require(state()==AL10.AL_PAUSED,"standalone loop source not paused");phase=16;return;
                case 16:
                    assertHeld(mc,s);
                    if(System.nanoTime()-heldSince<3_000_000_000L)return;
                    System.out.println("SS_GAMEPAUSE_EDGE_LOOP_HELD generation="+s.generation+" tick="+s.tick+" offset="+heldOffset);
                    resume(mc,17);return;
                case 17:
                    require(s.generation==initialGeneration+4&&s.secondId.equals(s.audioId)&&s.trackOrdinal==4&&resource()==original,"standalone loop changed identity/generation");
                    if(!snap.playing()||snap.decodedBytes()<=loopBytes)return;
                    System.out.println("SS_GAMEPAUSE_EDGE_LOOP_PASS generation="+s.generation+" decodedBefore="+loopBytes+" decodedAfter="+snap.decodedBytes()+" sameResource=true");
                    http.close();http=null;phase=18;
                    System.out.println("SS_GAMEPAUSE_EDGE_PASS backendOnly=true");mc.shutdown();return;
                default:throw new IllegalStateException("Unexpected edge phase "+phase);
            }
        }catch(Exception e){if(http!=null){http.close();http=null;}throw new IllegalStateException("SS_GAMEPAUSE_EDGE_FAIL phase="+phase,e);}
    }
    private static void capture()throws Exception{original=resource();source=(int)field(original,"sourceID");}
    private static int state(){return AL10.alGetSourcei(source,AL10.AL_SOURCE_STATE);}
    private static int queued(){return AL10.alGetSourcei(source,AL10.AL_BUFFERS_QUEUED)-AL10.alGetSourcei(source,AL10.AL_BUFFERS_PROCESSED);}
    private static void pause(Minecraft mc,int next){mc.displayGuiScreen(new GuiIngameMenu());phase=next;}
    private static void resume(Minecraft mc,int next){mc.displayGuiScreen(null);phase=next;}
    private static boolean trulyPaused(Minecraft mc)throws Exception{return mc.isGamePaused()&&(boolean)field(mc.getIntegratedServer(),"isGamePaused");}
    private static void freeze(Snapshot s){frozen=s;heldSince=System.nanoTime();heldOffset=AL10.alGetSourcef(source,AL11.AL_SEC_OFFSET);}
    private static void assertFrozen(Minecraft mc,Snapshot s)throws Exception{require(trulyPaused(mc)&&s.tick==frozen.tick&&s.generation==frozen.generation&&s.trackOrdinal==frozen.trackOrdinal&&s.audioId.equals(frozen.audioId)&&s.elapsed==frozen.elapsed,"authoritative pause identity/clock changed");}
    private static void assertHeld(Minecraft mc,Snapshot s)throws Exception{assertFrozen(mc,s);require(resource()==original&&state()==AL10.AL_PAUSED&&Math.abs(AL10.alGetSourcef(source,AL11.AL_SEC_OFFSET)-heldOffset)<.15f,"same native source/offset not held");}
    private static Object resource()throws Exception{Field f=ClientAudioPlayer.class.getDeclaredField("networkResources");f.setAccessible(true);return ((Map<?,?>)f.get(null)).get(KEY);}
    private static Object field(Object target,String name)throws Exception{Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
}
