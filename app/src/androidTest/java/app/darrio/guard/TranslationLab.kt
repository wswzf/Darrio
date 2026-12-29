package app.darrio.guard

import android.os.Build
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Intentionally install an ARM-only debug build on an isolated x86_64 AVD with a native bridge. */
@RunWith(AndroidJUnit4::class)
class TranslationLab {
    @Test fun showsCompatiblePackageInsteadOfStartingNativeCore() {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        require(BuildConfig.DEBUG && c.packageName.endsWith(".dev"))
        val problem=Devices.abiProblem(c)
        assertNotNull(Build.SUPPORTED_ABIS.toList().toString()+" / "+Os.uname().machine+" / "+
            c.applicationInfo.nativeLibraryDir.substringAfterLast('/'),problem)
        assertTrue(Devices.checklist(c).any{it.label=="安装包架构" && it.state==CheckState.WARN})
        val n=Importer.link("socks5://127.0.0.1:18480#Local")
        Engine(c,n).use{ e->
            val error=runCatching{e.start(null)}.exceptionOrNull()
            assertTrue(error is UserIssue)
            assertEquals(problem,(error as UserIssue).reason)
            assertFalse(e.alive)
        }
    }
}
