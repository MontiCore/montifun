// (c) https://github.com/MontiCore/monticore
package de.monticore.mf.montifun.codegen.javagen;

import de.monticore.mf.montifun.MF2CD.MF2CDVisitor;
import de.monticore.symbols.basicsymbols._symboltable.FunctionSymbol;
import de.monticore.symboltable.IArtifactScope;

/**
 * Each MontiFun artifact is generated to a class
 * with a static method per function.
 *
 * @deprecated only exists until we have this information IN the symbol.
 */
@Deprecated
public class MontiFunJavaGenUtil {

  /**
   * @return whether the function is declared directly in an artifact,
   *     e.g., in a MontiFun artifact or in its symbol table
   *     loaded by another language,
   *     and thus generated to a static method
   */
  public static boolean isTopLevelFunction(FunctionSymbol func) {
    return func.getEnclosingScope() instanceof IArtifactScope;
  }

  /**
   * @return the qualified name of the class generated for the artifact
   *     of a top-level function, e.g., {@code ocllib.Kalendertage}
   */
  public static String getGeneratedClassName(FunctionSymbol func) {
    IArtifactScope artifactScope = (IArtifactScope) func.getEnclosingScope();
    return artifactScope.getPackageName().isEmpty()
        ? MF2CDVisitor.DEFAULT_PACKAGE + "." + artifactScope.getFullName()
        : artifactScope.getFullName();
  }

}
