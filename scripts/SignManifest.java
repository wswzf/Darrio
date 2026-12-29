import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Signs a release descriptor locally with the APK signing identity. Never exports the private key. */
class SignManifest {
    public static void main(String[] args) throws Exception {
        if (args.length!=2) throw new IllegalArgumentException("input output");
        Properties settings=new Properties();
        try(var in=Files.newInputStream(Path.of("private","signing.properties"))){settings.load(in);}
        var secret=settings.getProperty("password").toCharArray();
        KeyStore store=KeyStore.getInstance("PKCS12");
        try(var in=Files.newInputStream(Path.of("private","darrio.p12"))){store.load(in,secret);}
        var signer=Signature.getInstance("SHA256withRSA");
        signer.initSign((PrivateKey)store.getKey("darrio",secret));
        Arrays.fill(secret,'\0');
        byte[] payload=Files.readAllBytes(Path.of(args[0]));
        signer.update(payload);
        byte[] signature=signer.sign();
        signer.initVerify(store.getCertificate("darrio"));
        signer.update(payload);
        if(!signer.verify(signature))throw new SignatureException("verification failed");
        Base64.Encoder encoder=Base64.getEncoder();
        Files.writeString(Path.of(args[1]),"{\"payload\":\""+encoder.encodeToString(payload)+"\",\"signature\":\""+
            encoder.encodeToString(signature)+"\"}\n",StandardCharsets.US_ASCII);
    }
}
