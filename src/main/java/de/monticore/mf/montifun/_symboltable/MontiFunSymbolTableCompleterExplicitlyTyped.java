// (c) https://github.com/MontiCore/monticore
package de.monticore.mf.montifun._symboltable;

import de.monticore.mf.montifun._ast.ASTMFConstantDeclaration;
import de.monticore.mf.montifun._ast.ASTMFFunctionDeclaration;
import de.monticore.mf.montifun._ast.ASTMFParameter;
import de.monticore.mf.montifun._visitor.MontiFunVisitor2;
import de.monticore.types.check.SymTypeExpression;
import de.se_rwth.commons.logging.Log;

import static de.monticore.types3.TypeCheck3.symTypeFromAST;

/**
 * Sets the explicitly declared types based on
 * {@link de.monticore.types.mcbasictypes._ast.ASTMCType}.
 */
public class MontiFunSymbolTableCompleterExplicitlyTyped
    implements MontiFunVisitor2 {

  @Override
  public void visit(ASTMFFunctionDeclaration node) {
    if (node.isPresentMCReturnType()) {
      SymTypeExpression type = symTypeFromAST(node.getMCReturnType());
      if (!type.isObscureType()) {
        node.getSymbol().setType(type);
      }
      // else – error already logged
    }
  }

  @Override
  public void visit(ASTMFConstantDeclaration node) {
    node.getSymbol().setIsReadOnly(true);
    if (node.isPresentMCType()) {
      SymTypeExpression type = symTypeFromAST(node.getMCType());
      if (!type.isObscureType()) {
        node.getSymbol().setType(type);
      }
      // else – error already logged
    }
  }

  @Override
  public void visit(ASTMFParameter node) {
    if (node.isPresentMCType()) {
      SymTypeExpression type = symTypeFromAST(node.getMCType());
      if (!type.isObscureType()) {
        node.getSymbol().setType(type);
      }
    }
    if (node.getSymbol().getType() == null) {
      Log.error(
          "0xDC725 unable to determine type of parameter",
          node.get_SourcePositionStart()
      );
    }
  }

}
