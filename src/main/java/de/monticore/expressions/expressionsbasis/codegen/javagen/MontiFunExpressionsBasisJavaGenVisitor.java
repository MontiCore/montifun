// (c) https://github.com/MontiCore/monticore
package de.monticore.expressions.expressionsbasis.codegen.javagen;

import de.monticore.codegen.javagen.JavaGenVisitorState;
import de.monticore.expressions.expressionsbasis._ast.ASTNameExpression;
import de.monticore.types.check.SymTypeExpression;
import de.monticore.types.check.SymTypeOfFunction;

import static de.monticore.codegen.javagen.SymTypeExpression2JavaConverter.getJavaTypePrint;
import static de.monticore.mf.montifun.codegen.javagen.MontiFunJavaGenUtil.getGeneratedClassName;
import static de.monticore.mf.montifun.codegen.javagen.MontiFunJavaGenUtil.isTopLevelFunction;
import static de.monticore.types3.SymTypeRelations.normalize;
import static de.monticore.types3.TypeCheck3.typeOf;

/**
 * small fix until we get template based symbol printing
 *
 * @deprecated only exists until we have this information IN the symbol.
 */
@Deprecated
public class MontiFunExpressionsBasisJavaGenVisitor
    extends ExpressionsBasisJavaGenVisitor {

  public MontiFunExpressionsBasisJavaGenVisitor(JavaGenVisitorState state) {
    super(state);
  }

  @Override
  public void traverse(ASTNameExpression node) {
    boolean didPrint = false;
    SymTypeExpression exprType = normalize(typeOf(node));
    if (exprType.isFunctionType()) {
      SymTypeOfFunction funcType = exprType.asFunctionType();
      if (funcType.hasSymbol() && isTopLevelFunction(funcType.getSymbol())) {
        // missing intersection types
        getPrinter().print("((");
        getPrinter().print(getJavaTypePrint(exprType));
        getPrinter().print(") ");
        getPrinter().print(getGeneratedClassName(funcType.getSymbol()));
        getPrinter().print("::");
        getPrinter().print(funcType.getSymbol().getName());
        getPrinter().print(")");
        didPrint = true;
      }
    }
    if (!didPrint) {
      super.traverse(node);
    }
  }

}
