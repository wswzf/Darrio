package app.darrio.fixture;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Independent synthetic traffic source for an isolated AVD. No account or app data. */
public class ProbeActivity extends Activity {
    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        recreate();
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView v = new TextView(this);
        v.setText("Darrio · 隔离网络测试\n");
        v.setPadding(60,180,40,50);
        v.setTextSize(20);
        setContentView(v);
        String stamp = getIntent().getStringExtra("test");
        if (stamp == null) return;
        if (stamp.equals("take-consent")) {
            // Only the lab grants this approval, and only to the fixture inside a fresh AVD.
            boolean ready = android.net.VpnService.prepare(this) == null;
            Log.i("DarrioProbe", "take-consent ready=" + ready);
            finish();
            return;
        }
        if (stamp.startsWith("share-")) {
            try { share(stamp); } catch(Exception e) { Log.e("DarrioProbe", "share failed", e); }
            return;
        }
        if (stamp.endsWith("bulk")) {
            new Thread(() -> {
                int valid=0;
                for(int k=0;k<20;k++){
                    try{
                        String data=run(stamp.startsWith("host")?"large-private":stamp.startsWith("adb")?"large-reverse":k%2==0?"large-domain":"large-private");
                        if(data.equals(!stamp.startsWith("host") && !stamp.startsWith("adb") && k%2==0?"fixture-proxy":"fixture-direct"))valid++;
                        else Log.w("DarrioProbe",stamp+" failed "+k+" "+data);
                    }catch(Exception e){Log.w("DarrioProbe",stamp+" failure "+k+" "+e.getClass().getSimpleName());}
                }
                Log.i("DarrioProbe",stamp+" bulk="+valid+"/20");
            }).start();
            return;
        }
        for (String scenario : new String[]{"private","fallback","v4","domain","v6","udp443","udp","dns","dnswire"}) {
            // The system resolver can reuse cached answers and retry for a minute. For the blocked
            // state always send an actual bounded DNS datagram instead of reading the system cache.
            if(stamp.endsWith("hold") && scenario.equals("dns"))continue;
            new Thread(() -> {
                String value;
                try { value = run(scenario); } catch (Exception e) {value = e.getClass().getSimpleName();}
                final String line = stamp + " " + scenario + " " + value;
                Log.i("DarrioProbe",line);
                runOnUiThread(() -> v.append(line+"\n"));
            }).start();
        }
    }
    private void share(String mode) throws Exception {
        boolean picture=mode.contains("qr");
        String payload=picture?"socks5://10.0.2.2:18480#QRSample":"http://10.0.2.2:18480#FileSample";
        if (mode.contains("original-qr")) {
            try (InputStream raw=getAssets().open("routing-v2.json");
                 BufferedReader lines=new BufferedReader(new InputStreamReader(raw, StandardCharsets.UTF_8))) {
                payload=lines.readLine();
            }
        }
        if(mode.contains("yaml")) payload="proxies:\n  - name: YamlSample\n    type: socks5\n    server: 127.0.0.1\n    port: 18483\n";
        if(mode.contains("json")) payload="{\"outbounds\":[{\"protocol\":\"http\",\"tag\":\"JsonSample\",\"settings\":{\"servers\":[{\"address\":\"127.0.0.1\",\"port\":18482}]}}]}";
        File parent=new File(getCacheDir(),"samples");
        parent.mkdirs();
        boolean original=mode.equals("share-photo-qr-release");
        File file=new File(parent,original?"sample-photo.jpg":picture?"qr.png":"node.txt");
        if(original && !file.isFile())throw new FileNotFoundException("请先将测试图放到独立测试应用的缓存目录");
        if(!original)try (FileOutputStream stream=new FileOutputStream(file)) {
            if(picture) {
                com.google.zxing.common.BitMatrix bits=new com.google.zxing.qrcode.QRCodeWriter()
                    .encode(payload,com.google.zxing.BarcodeFormat.QR_CODE,720,720);
                android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(720,720,android.graphics.Bitmap.Config.ARGB_8888);
                int[] pixels=new int[720*720];
                for(int y=0;y<720;y++) for(int x=0;x<720;x++) pixels[y*720+x]=bits.get(x,y)?0xff000000:0xffffffff;
                bitmap.setPixels(pixels,0,720,0,0,720,720);
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream);
                bitmap.recycle();
            } else stream.write(payload.getBytes(StandardCharsets.UTF_8));
        }
        String pkg=mode.endsWith("-release")?"app.darrio.guard":"app.darrio.guard.dev";
        android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(this,"app.darrio.fixture.samples",file);
        android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_SEND);
        i.setType(original?"image/jpeg":picture?"image/png":"text/plain").putExtra(android.content.Intent.EXTRA_STREAM,uri);
        i.setClassName(pkg,"app.darrio.guard.MainActivity");
        i.setClipData(android.content.ClipData.newRawUri("sample",uri));
        if (!mode.contains("denied")) i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(i);
        finish();
    }
    String run(String mode) throws Exception {
        if (mode.equals("dns")) return InetAddress.getByName("isolated.test").getHostAddress();
        if (mode.equals("dnswire")) {
            byte[] query={18,52,1,0,0,1,0,0,0,0,0,0,8,'i','s','o','l','a','t','e','d',4,'t','e','s','t',0,0,1,0,1};
            try (DatagramSocket socket=new DatagramSocket()) {
                socket.setSoTimeout(3500);
                socket.connect(InetAddress.getByName("1.1.1.1"),53);
                socket.send(new DatagramPacket(query,query.length));
                DatagramPacket answer=new DatagramPacket(new byte[2048],2048);
                socket.receive(answer);
                byte[] bytes=answer.getData();
                int n=answer.getLength();
                if(n<query.length+16 || bytes[0]!=18 || bytes[1]!=52 || (bytes[2]&128)==0 || bytes[7]!=1)
                    return "invalid-dns-answer";
                return InetAddress.getByAddress(java.util.Arrays.copyOfRange(bytes,n-4,n)).getHostAddress();
            }
        }
        if (mode.startsWith("udp")) {
            try (DatagramSocket d=new DatagramSocket()) {
                byte[] b = "local-fixture".getBytes(StandardCharsets.UTF_8);
                d.setSoTimeout(3000);
                d.send(new DatagramPacket(b,b.length,InetAddress.getByName("9.9.9.9"),mode.equals("udp")?50444:443));
                DatagramPacket res=new DatagramPacket(new byte[128],128);
                d.receive(res);
                return new String(res.getData(),0,res.getLength(),StandardCharsets.UTF_8);
            }
        }
        boolean bulk=mode.startsWith("large-");
        if(bulk)mode=mode.substring(6);
        String dst = mode.equals("reverse") ? "127.0.0.1" : mode.equals("private") || mode.equals("domain") ? "10.0.2.2" :
            mode.equals("v4") ? "160.79.104.9" : mode.equals("v6") ? "2607:6bc0::1" : "9.9.9.9";
        String host=mode.equals("domain")?"claude.ai":dst;
        try (Socket s=new Socket()) {
            s.setSoTimeout(4500);
            s.connect(new InetSocketAddress(dst,18481),4000);
            s.getOutputStream().write(("GET /"+(bulk?"large":"fixture")+" HTTP/1.1\r\nHost: "+host+(bulk && mode.equals("private")?"\r\nX-Fixture: paced":"")+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            InputStream input=s.getInputStream();
            ByteArrayOutputStream received=new ByteArrayOutputStream();
            byte[] packet=new byte[8192];
            int size;
            while((size=input.read(packet))!=-1){
                received.write(packet,0,size);
                if(received.size()>120000)return "oversize";
            }
            byte[] raw=received.toByteArray();
            String source=new String(raw,StandardCharsets.ISO_8859_1);
            int split=source.indexOf("\r\n\r\n");
            if(split<0)return "no-answer";
            int count=-1;
            for(String ln:source.substring(0,split).split("\r\n")){
                if(ln.startsWith("Content-Length: "))count=Integer.parseInt(ln.substring(16));
            }
            String value=source.substring(split+4);
            if(count!=value.length()){
                int first=value.indexOf('|')+1;
                int delta=-1;
                for(int k=first;k<value.length();k++)if(value.charAt(k)!="0123456789abcdef".charAt((k-first)%16)){delta=k;break;}
                return "incomplete-"+value.length()+"-of-"+count+"-raw="+raw.length+"-diff="+delta;
            }
            if(bulk){
                int sep=value.indexOf('|');
                if(sep<0 || value.length()-sep-1!=4097*16)return "bad-length";
                for(int i=0;i<4097*16;i++)if(value.charAt(sep+1+i)!="0123456789abcdef".charAt(i%16))return "bad-body";
                value=value.substring(0,sep);
            }
            return value.startsWith("fixture-") ? (bulk?value:value+" verified="+count) : "no-answer";
        }
    }
}

