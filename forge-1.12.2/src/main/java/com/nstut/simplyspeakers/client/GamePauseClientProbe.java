package com.nstut.simplyspeakers.client;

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

/** Real pause-menu and OpenAL lifecycle witness, only in an opted-in fresh world. */
public final class GamePauseClientProbe {
    private static final String KEY="net_"+GamePauseServerProbe.ID;
    private static int phase, menuTicks;
    private static long reloadEpoch;
    private static int reloadGeneration;
    private static long start=System.nanoTime(), pauseStart;
    private static Snapshot frozen;
    private static Object original;
    private static int source;
    private static float sampleOffset;
    private static boolean pauseViolation, loggedResume, loggedUi, uiProgress, volumeWitness;
    private static double initialUiPosition;
    private static long initialUiTick;
    private static float poweredGain;
    private static int pauses;
    private static long resumeStart;
    private static com.nstut.simplyspeakers.client.screens.SpeakerScreen speakerScreen;
    private GamePauseClientProbe(){}
    public static void tick(Minecraft mc){
        if(!GamePauseServerProbe.enabled()||phase==5)return;
        if(GamePauseServerProbe.edges()){GamePauseEdgeClientProbe.tick(mc);return;}
        try{
            require(System.nanoTime()-start<180_000_000_000L,"native pause probe timed out at phase "+phase);
            if(phase==0){
                if(!(mc.currentScreen instanceof GuiMainMenu)||++menuTicks<20)return;
                phase=1;mc.launchIntegratedServer("pause-"+System.nanoTime(),"Disposable pause acceptance",new WorldSettings(44L,GameType.CREATIVE,false,false,WorldType.FLAT));return;
            }
            if(mc.world==null||mc.player==null||mc.getIntegratedServer()==null)return;
            Snapshot s=GamePauseServerProbe.sample;if(s==null)return;
            ClientAudioPlayer.VerificationSnapshot snapshot=ClientAudioPlayer.verificationSnapshot(KEY);
            if (phase == 6) {
                require(s.generation == reloadGeneration && s.firstId.equals(s.audioId), "reload restarted track");
                if (!ClientAudioPlayer.contextAvailable() || ClientAudioPlayer.contextEpoch() <= reloadEpoch
                        || !snapshot.playing() || snapshot.decodedBytes() == 0 || resource() == original) return;
                require(snapshot.sources() == 1, "duplicate OpenAL source after reload");
                System.out.println("SS_SOUND_RELOAD_PASS epoch=" + reloadEpoch + "->" + ClientAudioPlayer.contextEpoch()
                        + " generation=" + s.generation + " decodedBytes=" + snapshot.decodedBytes());
                phase = 5;
                mc.shutdown();
                return;
            }
            if(phase==1){
                if(!snapshot.playing()||snapshot.decodedBytes()==0||snapshot.emitters()<2||!s.firstId.equals(s.audioId))return;
                original=resource();source=(int)field(original,"sourceID");require(s.elapsed<9,"too little first-track time remaining");
                if (Boolean.getBoolean("simplyspeakers.soundReloadAcceptance")) {
                    reloadEpoch = ClientAudioPlayer.contextEpoch();
                    reloadGeneration = s.generation;
                    System.out.println("SS_SOUND_BEFORE_RELOAD epoch=" + reloadEpoch + " decodedBytes=" + snapshot.decodedBytes());
                    phase = 6;
                    mc.getSoundHandler().onResourceManagerReload(mc.getResourceManager());
                    return;
                }
                mc.displayGuiScreen(new GuiIngameMenu());phase=2;return;
            }
            if(phase==2){
                if(!mc.isGamePaused()||!serverPaused(mc))return;
                frozen=s;sampleOffset=AL10.alGetSourcef(source,AL11.AL_SEC_OFFSET);pauseStart=System.nanoTime();phase=3;
                System.out.println("SS_GAMEPAUSE_START tick="+s.tick+" elapsed="+s.elapsed+" generation="+s.generation+" clientTick="+mc.world.getTotalWorldTime()+" alState="+AL10.alGetSourcei(source,AL10.AL_SOURCE_STATE)+" alOffset="+sampleOffset);return;
            }
            if(phase==3){
                require(mc.isGamePaused()&&serverPaused(mc),"native integrated game stopped being paused");
                require(s.tick==frozen.tick&&s.generation==frozen.generation&&s.audioId.equals(frozen.audioId)&&s.elapsed==frozen.elapsed,"authoritative clock advanced in pause");
                if(System.nanoTime()-pauseStart<(pauses==0?14_000_000_000L:1_500_000_000L))return;
                boolean same=resource()==original;int state=same?AL10.alGetSourcei(source,AL10.AL_SOURCE_STATE):-1;float offset=same?AL10.alGetSourcef(source,AL11.AL_SEC_OFFSET):-1;
                System.out.println("SS_GAMEPAUSE_HELD tick="+s.tick+" elapsed="+s.elapsed+" generation="+s.generation+" sameResource="+same+" alState="+state+" alOffset="+offset+" frozenOffset="+sampleOffset);
                pauseViolation|=!(same&&state==AL10.AL_PAUSED&&Math.abs(offset-sampleOffset)<.15f);
                pauses++;
                mc.displayGuiScreen(null);resumeStart=System.nanoTime();phase=4;return;
            }
            if(phase==4){
                if(mc.isGamePaused()||serverPaused(mc))return;
                if(s.firstId.equals(s.audioId)){
                    if(!loggedResume){
                        loggedResume=true;
                        System.out.println("SS_GAMEPAUSE_RESUME tick="+s.tick+" elapsed="+s.elapsed+" remaining="+(GamePauseServerProbe.firstDuration-s.elapsed)+" sources="+snapshot.sources()+" playing="+snapshot.playing());
                        speakerScreen=new com.nstut.simplyspeakers.client.screens.SpeakerScreen(s.position);mc.displayGuiScreen(speakerScreen);return;
                    }
                    if(!uiProgress&&mc.currentScreen==speakerScreen){
                        Object duration=field(speakerScreen,"duration"), position=field(speakerScreen,"position");
                        double total=((Number)((com.nstut.openui.state.Signal<?>)duration).get()).doubleValue(), now=((Number)((com.nstut.openui.state.Signal<?>)position).get()).doubleValue();
                        if(total>0&&now>0){
                            require(Math.abs(total-GamePauseServerProbe.firstDuration)<.05,"native UI duration differs from decoded manifest");
                            // Local packet delivery + UI tick interpolation may lag the server by a few ticks.
                            require(Math.abs(now-s.elapsed)<.6,"native UI elapsed diverges from authoritative server position");
                            require(!speakerScreen.doesGuiPauseGame()&&!mc.isGamePaused(),"speaker UI must not pause the world");
                            if(!loggedUi){loggedUi=true;initialUiPosition=now;initialUiTick=s.tick;System.out.println("SS_GAMEPAUSE_UI remaining="+(total-now)+" serverElapsed="+s.elapsed+" uiElapsed="+now+" sources="+snapshot.sources()+" playing="+snapshot.playing()+" screenPauses=false");}
                            else if(s.tick-initialUiTick>=4&&now-initialUiPosition>=.1){uiProgress=true;System.out.println("SS_GAMEPAUSE_UI_PROGRESS elapsed="+now+" tick="+s.tick);}
                        }
                    }
                    if(!pauseViolation&&System.nanoTime()-resumeStart>300_000_000L){
                        require(resource()==original&&snapshot.playing(),"same track did not resume");
                        if(uiProgress&&pauses==1){
                            if(Math.abs(clientProxyVolume(s)-.8f)>.001)return;
                            require(Math.abs(s.proxyVolume-.8f)<.001,"powered proxy volume missing");
                            poweredGain=AL10.alGetSourcef(source,AL10.AL_GAIN);
                            require(poweredGain>.25f,"proxy did not contribute actual dominant native gain");
                            GamePauseServerProbe.decreaseProxyVolume=true;
                            mc.displayGuiScreen(new GuiIngameMenu());phase=2;return;
                        }
                        if(pauses==2&&Math.abs(s.proxyVolume)<.001&&!volumeWitness){
                            float clientVolume=clientProxyVolume(s), gain=AL10.alGetSourcef(source,AL10.AL_GAIN);
                            // Wait for the real settings packet and the next spatial mixer update.
                            if(Math.abs(clientVolume)<.001&&gain>0&&gain<poweredGain-.1f){
                                volumeWitness=true;
                                System.out.println("SS_GAMEPAUSE_PROXY_VOLUME_PASS generation="+s.generation+" serverVolume="+s.proxyVolume+" clientVolume="+clientVolume+" gainBefore="+poweredGain+" gainAfter="+gain+" sameResource=true");
                            }
                        }
                    }
                    return;
                }
                require(s.secondId.equals(s.audioId)&&s.generation==frozen.generation+1,"playlist did not advance exactly once");
                if(!snapshot.playing()||resource()==original)return;
                require(loggedUi&&uiProgress,"native speaker UI clock did not advance under non-pausing screen");
                System.out.println("SS_GAMEPAUSE_ADVANCE generation="+s.generation+" tick="+s.tick+" backendOnly=true");
                require(!pauseViolation,"custom source drained or advanced during true pause");
                require(pauses==2&&volumeWitness,"repeated native pause or proxy controller volume did not complete");
                System.out.println("SS_GAMEPAUSE_PASS generation="+s.generation+" tick="+s.tick+" backendOnly=true");phase=5;mc.shutdown();
            }
        }catch(Exception e){throw new IllegalStateException("SS_GAMEPAUSE_FAIL",e);}
    }
    @SuppressWarnings("unchecked")
    private static float clientProxyVolume(Snapshot s)throws Exception{
        Field f=ClientAudioPlayer.class.getDeclaredField("membership");f.setAccessible(true);
        PlaybackMembership<net.minecraft.util.math.BlockPos> membership=(PlaybackMembership<net.minecraft.util.math.BlockPos>)f.get(null);
        com.nstut.simplyspeakers.SpeakerSettings settings=membership.getSettings(s.position.add(1,0,0));
        return settings==null?-1:settings.maxVolume();
    }
    private static boolean serverPaused(Minecraft mc)throws Exception{return (boolean)field(mc.getIntegratedServer(),"isGamePaused");}
    private static Object resource()throws Exception{Field f=ClientAudioPlayer.class.getDeclaredField("networkResources");f.setAccessible(true);return ((Map<?,?>)f.get(null)).get(KEY);}
    private static Object field(Object target,String name)throws Exception{Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
}
