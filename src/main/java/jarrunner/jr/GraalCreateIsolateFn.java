package jarrunner.jr;

import org.teavm.interop.Address;
import org.teavm.interop.Function;

/** A GraalVM native-image shared library's {@code int graal_create_isolate(params*, isolate**, thread**)}. */
public abstract class GraalCreateIsolateFn extends Function {
    public abstract int invoke(Address params, Address isolateOut, Address threadOut);
}
