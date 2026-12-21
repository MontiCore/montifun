// (c) https://github.com/MontiCore/monticore
package de.monticore.mf.montifun._symboltable;

import de.monticore.mf.montifun._ast.ASTMFConstantDeclaration;
import de.monticore.mf.montifun._ast.ASTMFFunctionDeclaration;
import de.monticore.mf.montifun._visitor.MontiFunHandler;
import de.monticore.mf.montifun._visitor.MontiFunTraverser;
import de.monticore.mf.montifun._visitor.MontiFunVisitor2;
import de.monticore.types.check.SymTypeExpression;

import static de.monticore.types3.TypeCheck3.typeOf;

// todo could be improved with dependency analysis (s.a. Haskell),
//   to type the declarations in order

/**
 * Sets types for declaration without explicit
 * {@link de.monticore.types.mcbasictypes._ast.ASTMCType}.
 * Should run after {@link MontiFunSymbolTableCompleterExplicitlyTyped}.
 */
public class MontiFunSymbolTableCompleterImplicitlyTyped
    implements MontiFunVisitor2, MontiFunHandler {

  protected MontiFunTraverser traverser;

  @Override
  public MontiFunTraverser getTraverser() {
    return traverser;
  }

  @Override
  public void setTraverser(MontiFunTraverser traverser) {
    this.traverser = traverser;
  }

  @Override
  public void endVisit(ASTMFFunctionDeclaration node) {
    if (!node.isPresentMCReturnType()) {
      SymTypeExpression type = typeOf(node.getExpression());
      if (!type.isObscureType()) {
        node.getSymbol().setType(type);
      }
      // else – error already logged
    }
  }

  @Override
  public void endVisit(ASTMFConstantDeclaration node) {
    if (!node.isPresentMCType()) {
      SymTypeExpression type = typeOf(node.getExpression());
      if (!type.isObscureType()) {
        node.getSymbol().setType(type);
      }
      // else – error already logged
    }
  }

}
