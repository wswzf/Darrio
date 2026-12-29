package app.darrio.guard;
import android.os.ParcelFileDescriptor;

// Only handles private pipes. The Android VPN descriptor never leaves the parent.
interface ICoreBridge {
    boolean begin(IBinder owner, in ParcelFileDescriptor input, in ParcelFileDescriptor packets);
    boolean running(IBinder owner);
    void finish(IBinder owner);
}
