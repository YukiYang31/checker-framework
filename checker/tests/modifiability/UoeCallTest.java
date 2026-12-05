// Tests the `call.throws.uoe` check: in a class that claims a capability, a method that requires
// the capability must not make a call that is bound at compile time and may throw
// UnsupportedOperationException.

import java.util.AbstractCollection;
import java.util.AbstractList;
import java.util.Iterator;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;

public class UoeCallTest {

  static class Helpers {
    static void mayThrow(boolean b) {
      if (b) {
        throw new UnsupportedOperationException();
      }
    }

    static void callsMayThrow(boolean b) {
      mayThrow(b);
    }

    static void doesNotThrow() {}

    static int recursive(int n) {
      return n <= 0 ? 0 : recursive(n - 1);
    }
  }

  static class Thrower {
    Thrower() {
      throw new UnsupportedOperationException();
    }
  }

  static class GrowableList extends AbstractList<String> {
    @Growable GrowableList() {}

    @Override
    public String get(int index) {
      return "value";
    }

    @Override
    public int size() {
      return 0;
    }

    // AbstractList.add(int, E) is annotated @ThrowsUnsupportedOperation.
    @Override
    public void add(@IteratorPolyMod @Growable GrowableList this, int index, String element) {
      // :: error: [call.throws.uoe]
      super.add(index, element);
    }

    private void fail() {
      throw new UnsupportedOperationException();
    }

    private void callsFail() {
      fail();
    }

    private void doesNotFail() {}

    final void finalFail() {
      throw new UnsupportedOperationException();
    }

    public boolean addPrivateHelper(@Growable GrowableList this, String s) {
      // :: error: [call.throws.uoe]
      fail();
      return true;
    }

    public boolean addTransitiveHelper(@Growable GrowableList this, String s) {
      // :: error: [call.throws.uoe]
      callsFail();
      return true;
    }

    public boolean addFinalHelper(@Growable GrowableList this, String s) {
      // :: error: [call.throws.uoe]
      finalFail();
      return true;
    }

    public boolean addStaticHelper(@Growable GrowableList this, String s) {
      // :: error: [call.throws.uoe]
      Helpers.mayThrow(s.isEmpty());
      // :: error: [call.throws.uoe]
      Helpers.callsMayThrow(s.isEmpty());
      return true;
    }

    public boolean addConstructor(@Growable GrowableList this, String s) {
      // :: error: [call.throws.uoe]
      new Thrower();
      return true;
    }

    public boolean addInLambda(@Growable GrowableList this, String s) {
      // :: error: [call.throws.uoe]
      Runnable r = () -> fail();
      r.run();
      return true;
    }

    public boolean addOk(@Growable GrowableList this, String s) {
      doesNotFail();
      Helpers.doesNotThrow();
      Helpers.recursive(3);
      return true;
    }

    // A method that does not require the capability may call a throwing helper.
    public void notAnOperation() {
      fail();
    }
  }

  // AbstractCollection.add(E) is annotated @ThrowsUnsupportedOperation.
  static class GrowableCollection extends AbstractCollection<String> {
    @Growable GrowableCollection() {}

    @Override
    public Iterator<String> iterator() {
      throw new UnsupportedOperationException();
    }

    @Override
    public int size() {
      return 0;
    }

    @Override
    public boolean add(@IteratorPolyMod @Growable GrowableCollection this, String s) {
      // :: error: [call.throws.uoe]
      return super.add(s);
    }
  }

  // A super call to an implementation that supports the operation is permitted.
  static class GrowableSubList extends GrowableList {
    @Growable GrowableSubList() {}

    @Override
    public boolean addOk(@Growable GrowableSubList this, String s) {
      return super.addOk(s);
    }
  }
}
