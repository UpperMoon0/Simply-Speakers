package com.nstut.simplyspeakers.testing;
import com.nstut.simplyspeakers.audio.StreamTracks;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.*;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Opt-in isolated native HTTP fixture, never changes production URL validation. */
public final class GamePauseHttpFixture implements AutoCloseable {
    public static final String URL="http://192.0.2.1/ss-pause-fixture.wav";
    private final HttpServer server;
    private final ProxySelector previous, selector;
    private final CountDownLatch releaseFirst=new CountDownLatch(1);
    private final AtomicInteger requests=new AtomicInteger();
    public volatile boolean firstResponseSent;
    private volatile Throwable failure;
    public GamePauseHttpFixture()throws IOException {
        if(!GamePauseServerProbe.edges())throw new IllegalStateException("Not disposable edge mode");
        if(!StreamTracks.isRemoteStreamUrlAllowed(URL)||StreamTracks.isRemoteStreamUrlAllowed("http://127.0.0.1/ss-pause-fixture.wav"))
            throw new IllegalStateException("Production SSRF contract changed");
        final byte[] bytes=WaveFixture.tone(GamePauseServerProbe.EDGE_SECONDS);
        server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),0),0);
        server.createContext("/",exchange->{
            int number=0;
            try{
                if(!"GET".equals(exchange.getRequestMethod())||!URL.equals(exchange.getRequestURI().toString())){
                    exchange.sendResponseHeaders(403,-1);
                    throw new IOException("Unexpected fixture request "+exchange.getRequestURI());
                }
                number=requests.incrementAndGet();
                if(number==1&&!releaseFirst.await(20,TimeUnit.SECONDS))throw new IOException("Response gate timed out");
                exchange.getResponseHeaders().set("Content-Type","audio/wav");
                exchange.getResponseHeaders().set("Connection","close");
                exchange.sendResponseHeaders(200,bytes.length);
                try(java.io.OutputStream out=exchange.getResponseBody()){
                    out.write(bytes,0,4096);out.flush();
                    if(number==1)firstResponseSent=true;
                    out.write(bytes,4096,bytes.length-4096);
                }
            }catch(Throwable error){if(number<=1)failure=error;}
            finally{exchange.close();}
        });
        server.setExecutor(command->{Thread t=new Thread(command,"ss-pause-fixture-http");t.setDaemon(true);t.start();});
        server.start();previous=ProxySelector.getDefault();
        final Proxy proxy=new Proxy(Proxy.Type.HTTP,server.getAddress());
        selector=new ProxySelector(){
            @Override public List<Proxy> select(URI uri){
                if(URL.equals(uri.toString()))return Collections.singletonList(proxy);
                return previous==null?Collections.singletonList(Proxy.NO_PROXY):previous.select(uri);
            }
            @Override public void connectFailed(URI uri,SocketAddress address,IOException cause){
                if(URL.equals(uri.toString()))failure=cause;
                else if(previous!=null)previous.connectFailed(uri,address,cause);
            }
        };
        ProxySelector.setDefault(selector);
        System.out.println("SS_GAMEPAUSE_HTTP_START loopback=true testNet=true directFallback=false normalValidation=true");
    }
    public int requests(){return requests.get();}
    public void releaseFirst(){releaseFirst.countDown();}
    public void check(){if(failure!=null)throw new IllegalStateException("Controlled HTTP fixture failed",failure);}
    @Override public void close(){
        releaseFirst.countDown();
        if(ProxySelector.getDefault()==selector)ProxySelector.setDefault(previous);
        server.stop(0);
        System.out.println("SS_GAMEPAUSE_HTTP_STOP requests="+requests.get());
    }
}
