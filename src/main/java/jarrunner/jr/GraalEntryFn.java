package jarrunner.jr;

import org.teavm.interop.Address;
import org.teavm.interop.Function;

/** The app's {@code int jr_main(graal_isolatethread_t*, int argc, char** argv)} entry in a native-image shared library. */
public abstract class GraalEntryFn extends Function {
    public abstract int invoke(Address thread, int argc, Address argv);
}
