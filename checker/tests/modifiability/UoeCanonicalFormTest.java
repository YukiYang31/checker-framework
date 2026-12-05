// Tests the `uoe.not.canonical` check: a collection class may create or throw
// UnsupportedOperationException only as the entire body of a method.

import java.util.AbstractList;
import java.util.Iterator;
import java.util.function.Supplier;

public class UoeCanonicalFormTest {

  static class MyUOE extends UnsupportedOperationException {}

  static class CollectionClass extends AbstractList<String> {
    @Override
    public String get(int index) {
      return "value";
    }

    @Override
    public int size() {
      return 0;
    }

    void canonical() {
      throw new UnsupportedOperationException();
    }

    void canonicalWithMessage() {
      throw new UnsupportedOperationException("message");
    }

    void canonicalSubclass() {
      throw new MyUOE();
    }

    void canonicalParenthesized() {
      throw (new UnsupportedOperationException());
    }

    void throwNull() {
      throw null;
    }

    boolean conditional(boolean b) {
      if (b) {
        // :: error: [uoe.not.canonical]
        throw new UnsupportedOperationException();
      }
      return true;
    }

    void conditionalSubclass(boolean b) {
      if (b) {
        // :: error: [uoe.not.canonical]
        throw new MyUOE();
      }
    }

    void nestedBlock() {
      {
        // :: error: [uoe.not.canonical]
        throw new UnsupportedOperationException();
      }
    }

    void afterStatement() {
      int x = 0;
      // :: error: [uoe.not.canonical]
      throw new UnsupportedOperationException();
    }

    void inTry() {
      try {
        // :: error: [uoe.not.canonical]
        throw new UnsupportedOperationException();
      } finally {
      }
    }

    void viaVariable() {
      // :: error: [uoe.not.canonical]
      UnsupportedOperationException e = new UnsupportedOperationException();
      // :: error: [uoe.not.canonical]
      throw e;
    }

    UnsupportedOperationException factory() {
      // :: error: [uoe.not.canonical]
      return new UnsupportedOperationException();
    }

    void viaFactory() {
      // :: error: [uoe.not.canonical]
      throw factory();
    }

    void viaConstructorReference() {
      // :: error: [uoe.not.canonical]
      Supplier<RuntimeException> s = UnsupportedOperationException::new;
    }

    void inLambda() {
      Runnable r =
          () -> {
            // :: error: [uoe.not.canonical]
            throw new UnsupportedOperationException();
          };
    }

    // A class nested in a collection class is checked only if it is a collection class itself.
    static class NotACollection {
      void conditional(boolean b) {
        if (b) {
          throw new UnsupportedOperationException();
        }
      }
    }
  }

  static class NotACollection {
    void conditional(boolean b) {
      if (b) {
        throw new UnsupportedOperationException();
      }
    }

    Iterator<String> iterator() {
      // An anonymous collection class is checked.
      return new Iterator<String>() {
        @Override
        public boolean hasNext() {
          return false;
        }

        @Override
        public String next() {
          if (!hasNext()) {
            // :: error: [uoe.not.canonical]
            throw new UnsupportedOperationException();
          }
          return "value";
        }
      };
    }
  }
}
