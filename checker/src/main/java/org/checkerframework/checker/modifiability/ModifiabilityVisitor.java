package org.checkerframework.checker.modifiability;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.util.TreePath;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.modifiability.qual.PreservesModifiability;
import org.checkerframework.checker.modifiability.qual.ThrowsUnsupportedOperation;
import org.checkerframework.checker.modifiability.qual.UnmodifiableParam;
import org.checkerframework.framework.source.SourceVisitor;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/**
 * Visitor for the aggregate ModifiabilityChecker.
 *
 * <p>The checks in this class are in the aggregate checker rather than in {@link
 * ModifiabilityBaseVisitor} because they do not depend on a modifiability hierarchy; running them
 * in each sub-checker would issue the same error five times.
 */
public class ModifiabilityVisitor extends SourceVisitor<Void, Void> {

  /** Fully-qualified name for {@link UnmodifiableParam}. */
  private static final String unmodifiableParamQualifiedName = UnmodifiableParam.class.getName();

  /** Fully-qualified name for {@link PreservesModifiability}. */
  private static final String preservesModifiabilityQualifiedName =
      PreservesModifiability.class.getName();

  /** {@link ModifiabilityChecker}. */
  private final ModifiabilityChecker checker;

  /** True when scanning a formal parameter type, including the receiver parameter. */
  private boolean inParameterType = false;

  /**
   * The types that the sub-checkers' {@code @RelevantJavaTypes} name: {@code Collection}, {@code
   * Iterator}, {@code Map}, and {@code Map.Entry}. A class that is a subtype of one of them is a
   * collection class.
   */
  private final List<TypeMirror> collectionTypes;

  /** True when scanning a collection class. */
  private boolean inCollectionClass = false;

  /**
   * Creates a {@link SourceVisitor} to use for scanning a source tree.
   *
   * @param checker the modifiability checker to invoke on the input source tree
   */
  protected ModifiabilityVisitor(ModifiabilityChecker checker) {
    super(checker);
    this.checker = checker;
    this.collectionTypes =
        CollectionsP.mapList(
            c -> TypesUtils.typeFromClass(c, types, elements),
            List.of(Collection.class, Iterator.class, Map.class, Map.Entry.class));
  }

  /** Sets {@link #inCollectionClass} while scanning {@code tree}. */
  @Override
  public Void visitClass(ClassTree tree, Void p) {
    boolean outerInCollectionClass = inCollectionClass;
    // Some anonymous classes have no element; see TreeUtils.elementFromDeclaration(ClassTree).
    TypeElement classElt = TreeUtils.elementFromDeclaration(tree);
    inCollectionClass =
        classElt != null
            && collectionTypes.stream()
                .anyMatch(t -> TypesUtils.isErasedSubtype(classElt.asType(), t, types));
    try {
      return super.visitClass(tree, p);
    } finally {
      inCollectionClass = outerInCollectionClass;
    }
  }

  /**
   * Issues an error if a collection class creates an {@link UnsupportedOperationException} other
   * than in a method whose entire body is {@code throw new UnsupportedOperationException(...)}.
   *
   * <p>{@link ModifiabilityBaseVisitor} recognizes only that form when it checks a method against
   * the class's constructor annotation, so a collection class must not throw the exception any
   * other way, such as under a condition.
   */
  @Override
  public Void visitNewClass(NewClassTree tree, Void p) {
    if (inCollectionClass
        && ModifiabilityBaseVisitor.isUOE(TreeUtils.typeOf(tree), types, elements)
        && !isEntireMethodBody(getCurrentPath())) {
      checker.reportError(tree, "uoe.not.canonical");
    }
    return super.visitNewClass(tree, p);
  }

  /**
   * Issues an error if a collection class throws an {@link UnsupportedOperationException} that it
   * does not create in the {@code throw} statement, such as one returned by a method.
   */
  @Override
  public Void visitThrow(ThrowTree tree, Void p) {
    ExpressionTree exception = TreeUtils.withoutParens(tree.getExpression());
    if (inCollectionClass
        && !(exception instanceof NewClassTree)
        && ModifiabilityBaseVisitor.isUOE(TreeUtils.typeOf(exception), types, elements)) {
      checker.reportError(tree, "uoe.not.canonical");
    }
    return super.visitThrow(tree, p);
  }

  /**
   * Issues an error if a collection class refers to a constructor of {@link
   * UnsupportedOperationException}, as in {@code orElseThrow(UnsupportedOperationException::new)}.
   */
  @Override
  public Void visitMemberReference(MemberReferenceTree tree, Void p) {
    if (inCollectionClass
        && tree.getMode() == MemberReferenceTree.ReferenceMode.NEW
        && ModifiabilityBaseVisitor.isUOE(
            TreeUtils.typeOf(tree.getQualifierExpression()), types, elements)) {
      checker.reportError(tree, "uoe.not.canonical");
    }
    return super.visitMemberReference(tree, p);
  }

  /**
   * Returns true if the {@code new} expression at {@code path} is thrown by a method whose entire
   * body is {@code throw new UnsupportedOperationException(...)}.
   *
   * @param path the path to a {@code new} expression
   * @return true if the expression is the entire body of a method, except for the {@code throw}
   */
  private boolean isEntireMethodBody(TreePath path) {
    return TreePathUtil.enclosingNonParen(path).enclosing() instanceof ThrowTree
        && TreePathUtil.enclosingMethodOrLambda(path) instanceof MethodTree method
        && ModifiabilityBaseVisitor.implIsUOE(method, types, elements);
  }

  /**
   * Sets {@link #inParameterType} while scanning this method's formal and receiver parameters, so
   * that {@link #visitAnnotation} can distinguish an allowed {@code @UnmodifiableParam} in a
   * parameter type from a disallowed one elsewhere in the same method.
   *
   * <p>The field needs no save-and-restore discipline, because neither a method declaration nor a
   * lambda expression can appear within a formal parameter. It is reset in a {@code finally} clause
   * because this visitor is reused for every compilation unit, and a stale true value would
   * suppress every subsequent {@code unmodparam.location} error.
   */
  @Override
  public Void visitMethod(MethodTree tree, Void p) {
    storeSuppressWarningsAnno(tree);
    checkPreservesModifiabilityLocation(tree);
    checkThrowsUnsupportedOperation(tree);
    scan(tree.getModifiers(), p);
    scan(tree.getReturnType(), p);
    scan(tree.getTypeParameters(), p);
    inParameterType = true;
    try {
      scan(tree.getParameters(), p);
      scan(tree.getReceiverParameter(), p);
    } finally {
      inParameterType = false;
    }
    scan(tree.getThrows(), p);
    scan(tree.getBody(), p);
    scan(tree.getDefaultValue(), p);
    return null;
  }

  /**
   * Sets {@link #inParameterType} while scanning this lambda's formal parameters, so that an
   * explicitly-typed lambda parameter can be annotated {@code @UnmodifiableParam}, just as a method
   * formal parameter can. An implicitly-typed lambda parameter has no type to annotate.
   */
  @Override
  public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
    inParameterType = true;
    try {
      scan(tree.getParameters(), p);
    } finally {
      inParameterType = false;
    }
    scan(tree.getBody(), p);
    return null;
  }

  /**
   * Issues an error if {@code tree} is annotated {@code @ThrowsUnsupportedOperation} but its body
   * is not exactly {@code throw new UnsupportedOperationException(...)}.
   *
   * <p>The annotation is a promise that other classes rely on: a class that inherits the method
   * without overriding it does not support the operation. A method with no body, such as an
   * abstract method, has no implementation to make the promise about, so it is an error too.
   *
   * @param tree a method declaration
   */
  private void checkThrowsUnsupportedOperation(MethodTree tree) {
    ExecutableElement methodElt = TreeUtils.elementFromDeclaration(tree);
    if (methodElt == null || methodElt.getAnnotation(ThrowsUnsupportedOperation.class) == null) {
      return;
    }
    if (!ModifiabilityBaseVisitor.implIsUOE(tree, types, elements)) {
      checker.reportError(tree, "throwsuoe.implementation.not.uoe");
    }
  }

  /**
   * Issues an error if {@code tree} is annotated as {@code @PreservesModifiability} but is not a
   * method that has exactly one formal parameter, which is not a varargs parameter, and a non-void
   * result.
   *
   * <p>These restrictions follow from what the annotation means: the method preserves modifiability
   * capabilities from its argument to its result. That requires a result and exactly one argument.
   * With more than one formal parameter, it would be ambiguous which argument the result depends
   * on. A varargs parameter is excluded because a call's argument might be an element of the
   * varargs array rather than the array itself, and that element has a different type than the
   * formal parameter.
   *
   * @param tree a method declaration
   */
  private void checkPreservesModifiabilityLocation(MethodTree tree) {
    ExecutableElement methodElt = TreeUtils.elementFromDeclaration(tree);
    if (methodElt == null || methodElt.getAnnotation(PreservesModifiability.class) == null) {
      return;
    }
    if (methodElt.getParameters().size() == 1
        && !methodElt.isVarArgs()
        && methodElt.getReturnType().getKind() != TypeKind.VOID) {
      return;
    }
    for (AnnotationTree annoTree : tree.getModifiers().getAnnotations()) {
      AnnotationMirror anno = TreeUtils.annotationFromAnnotationTree(annoTree);
      if (anno != null
          && AnnotationUtils.areSameByName(anno, preservesModifiabilityQualifiedName)) {
        checker.reportError(annoTree, "preservesmodifiability.location");
        return;
      }
    }
    checker.reportError(tree, "preservesmodifiability.location");
  }

  @Override
  public Void visitAnnotation(AnnotationTree tree, Void p) {
    // The implementation of annotationFromAnnotationTree just returns a field of tree, so it's fine
    // to always get it.
    AnnotationMirror annotation = TreeUtils.annotationFromAnnotationTree(tree);
    if (!inParameterType
        && annotation != null
        && AnnotationUtils.areSameByName(annotation, unmodifiableParamQualifiedName)) {
      checker.reportError(tree, "unmodparam.location");
    }
    return super.visitAnnotation(tree, p);
  }
}
