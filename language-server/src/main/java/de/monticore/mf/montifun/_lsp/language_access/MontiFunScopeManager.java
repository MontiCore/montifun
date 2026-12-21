/* (c) https://github.com/MontiCore/monticore */
package de.monticore.mf.montifun._lsp.language_access;

import de.monticore.io.paths.MCPath;
import de.monticore.mf.montifun._ast.ASTMFCompilationUnit;
import de.monticore.mf.montifun._symboltable.IMontiFunArtifactScope;
import de.monticore.mf.montifun.util.MFSymbolTableUtil;
import de.se_rwth.commons.logging.Log;

/**
 * initializes the scopes for the LSP
 */
public class MontiFunScopeManager extends MontiFunScopeManagerTOP {

  @Override
  public void initGlobalScope(MCPath modelPath) {
    super.initGlobalScope(modelPath);
    MFSymbolTableUtil.prepareMillWithoutInit();
  }

  @Override
  public MontiFunArtifactScopeWithFindings createArtifactScope(
      ASTMFCompilationUnit ast,
      IMontiFunArtifactScope oldArtifactScope
  ) {
    MontiFunArtifactScopeWithFindings result =
        super.createArtifactScope(ast, oldArtifactScope);
    if (result.scope != null) {
      syncAccessGlobalScope(gs -> {
        Log.getFindings().clear();
        MFSymbolTableUtil.runSymTabCompleter(ast);
        result.findings.addAll(Log.getFindings());
      });
    }
    return result;
  }

}
