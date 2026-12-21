// (c) https://github.com/MontiCore/monticore
package de.monticore.mf.montifun.codegen.javagen;

import de.monticore.codegen.javagen.JavaGenVisitorState;
import de.monticore.expressions.commonexpressions._ast.ASTCallExpression;
import de.monticore.expressions.commonexpressions.codegen.javagen.CommonExpressionsJavaGenVisitor;
import de.monticore.types.check.SymTypeExpression;
import de.monticore.types.check.SymTypeOfFunction;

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
public class MontiFunCommonExpressionsJavaGenVisitor
    extends CommonExpressionsJavaGenVisitor {

  public MontiFunCommonExpressionsJavaGenVisitor(JavaGenVisitorState state) {
    super(state);
  }

  @Override
  public void traverse(ASTCallExpression node) {
    SymTypeExpression calleeType = normalize(typeOf(node.getExpression()));
    if (calleeType.isFunctionType()
        && calleeType.asFunctionType().hasSymbol()
        && isTopLevelFunction(calleeType.asFunctionType().getSymbol())
    ) {
      SymTypeOfFunction funcType = calleeType.asFunctionType();
      getPrinter().print(getGeneratedClassName(funcType.getSymbol()) + ".");
      printTypeArguments(funcType.getTypeArguments());
      getPrinter().print(funcType.getSymbol().getName());
      printArguments(node.getArguments().getExpressionList(),
          funcType.getWithFixedArity(node.getArguments().sizeExpressions())
              .getArgumentTypeList()
      );
    }
    else {
      super.traverse(node);
    }
  }

}
