import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.nativeimage.c.type.CCharPointer;

/** The optional entry jr calls once per property before jr_main (PRP-001Z). Left out of the "old" library build. */
public class SetProperty {
    @CEntryPoint(name = "jr_set_property")
    static void setProperty(IsolateThread thread, CCharPointer key, CCharPointer value) {
        System.setProperty(Props.utf8(key), Props.utf8(value));
    }
}
