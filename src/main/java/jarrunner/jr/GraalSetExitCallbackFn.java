package jarrunner.jr;

import org.teavm.interop.Address;
import org.teavm.interop.Function;

/** The jarrunner entry's {@code void jr_set_exit_callback(graal_isolatethread_t*, void (*cb)(void))}, thread first. */
public abstract class GraalSetExitCallbackFn extends Function {
    public abstract void invoke(Address thread, Address callback);
}
