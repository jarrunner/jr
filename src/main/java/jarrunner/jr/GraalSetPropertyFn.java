package jarrunner.jr;

import org.teavm.interop.Address;
import org.teavm.interop.Function;

/** The optional {@code void jr_set_property(graal_isolatethread_t*, const char* key, const char* value)} of a native-image
 *  library: jr calls it once per io.github.jarrunner.jr.* property, UTF-8, before jr_main (PRP-001Z). */
public abstract class GraalSetPropertyFn extends Function {
    public abstract void invoke(Address thread, Address key, Address value);
}
