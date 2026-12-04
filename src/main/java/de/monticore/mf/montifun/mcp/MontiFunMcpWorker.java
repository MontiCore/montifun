// (c) https://github.com/MontiCore/monticore
package de.monticore.mf.montifun.mcp;

import de.monticore.mf.montifun.MontiFunTool;
import de.monticore.mf.montifun.util.MontiFunRepl;
import de.se_rwth.commons.logging.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Runs the command line tool or the REPL repeatedly within one (warm) JVM
 * on behalf of the {@link MontiFunMcpServer}.
 * Requests are read from stdin,
 * results (whether the run succeeded) and its output are written to stdout.
 * Errors do not exit the JVM, but abort the run.
 * <p>
 * Usage: {@code MontiFunMcpWorker <worker class> <tool class>},
 * where the worker class is this class or a subclass
 * with a public constructor taking the tool class.
 *
 * Note: AI generated code.
 * Don't bother changing it manually.
 */
public class MontiFunMcpWorker {

  /**
   * Kinds of requests
   */
  public enum Kind {
    /**
     * Runs the command line tool, the values of the request are its arguments
     */
    TOOL,
    /**
     * Evaluates inputs in a new REPL, the values of the request are the inputs.
     * An input {@code :import <file>} loads the declarations of a model.
     */
    REPL
  }

  protected static final String IMPORT = ":import ";

  /**
   * Thrown instead of exiting the JVM on errors
   */
  protected static class AbortedException extends RuntimeException {
  }

  protected final Class<? extends MontiFunTool> toolClass;

  public MontiFunMcpWorker(Class<? extends MontiFunTool> toolClass) {
    this.toolClass = checkNotNull(toolClass);
  }

  public static void main(String[] args) throws Exception {
    // do not outlive the server, even if it is killed
    ProcessHandle.current().parent()
        .ifPresent(server -> server.onExit().thenRun(() -> System.exit(0)));

    Class<? extends MontiFunTool> toolClass =
        Class.forName(args[1]).asSubclass(MontiFunTool.class);
    Class.forName(args[0]).asSubclass(MontiFunMcpWorker.class)
        .getConstructor(Class.class)
        .newInstance(toolClass)
        .serve();
  }

  /**
   * Handles requests until the server closes stdin
   */
  public void serve() throws IOException {
    DataInputStream requests = new DataInputStream(new BufferedInputStream(System.in));
    DataOutputStream results = new DataOutputStream(new BufferedOutputStream(System.out));
    // everything printed is part of the output of a run, not of the results
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
    System.setOut(capture);
    System.setErr(capture);
    System.setIn(new ByteArrayInputStream(new byte[0]));

    warmUp();
    results.writeBoolean(true); // ready
    results.flush();

    while (true) {
      Kind kind;
      List<String> values = new ArrayList<>();
      try {
        kind = Kind.valueOf(readString(requests));
        int count = requests.readInt();
        for (int i = 0; i < count; i++) {
          values.add(readString(requests));
        }
      }
      catch (EOFException e) {
        // the server is gone; exit, even if threads of a run are still running
        System.exit(0);
        return;
      }
      output.reset();
      boolean ok = run(kind, values);
      results.writeBoolean(ok);
      writeString(results, output.toString(StandardCharsets.UTF_8));
      results.flush();
    }
  }

  /**
   * Handles a request, the run may print to System.out
   *
   * @return whether the run succeeded without errors
   */
  protected boolean run(Kind kind, List<String> values) {
    Log.init();
    Log.setErrorHook(() -> {
      throw new AbortedException();
    });
    try {
      return kind == Kind.REPL ? runRepl(values) : runTool(values);
    }
    catch (AbortedException e) {
      return false;
    }
    catch (Throwable t) {
      printInternalError(t);
      return false;
    }
  }

  /**
   * Runs the command line tool
   *
   * @return whether the run succeeded without errors
   */
  protected boolean runTool(List<String> args) throws ReflectiveOperationException {
    createTool().run(args.toArray(new String[0]));
    return Log.getErrorCount() == 0;
  }

  /**
   * Evaluates the inputs in a new REPL, printing each input before its output
   *
   * @return whether all inputs were evaluated without errors
   */
  protected boolean runRepl(List<String> inputs) {
    MontiFunRepl repl = createRepl();
    boolean ok = true;
    for (String input : inputs) {
      System.out.println("> " + input);
      if (input.strip().equals(":exit")) {
        break;
      }
      Log.getFindings().clear();
      try {
        if (input.startsWith(IMPORT)) {
          // the REPL's own :import does not support paths with spaces
          repl.importModelFile(Paths.get(input.substring(IMPORT.length()).strip()));
        }
        else {
          repl.evaluateInput(input);
        }
      }
      catch (Exception e) {
        if (Log.getErrorCount() == 0) {
          printInternalError(e);
          ok = false;
        }
      }
      ok &= Log.getErrorCount() == 0;
    }
    return ok;
  }

  /**
   * @return a new command line tool for one run
   */
  protected MontiFunTool createTool() throws ReflectiveOperationException {
    return toolClass.getDeclaredConstructor().newInstance();
  }

  /**
   * @return a new REPL for one run
   */
  protected MontiFunRepl createRepl() {
    return new MontiFunRepl();
  }

  protected void printInternalError(Throwable t) {
    System.out.println("[ERROR] 0xD6671 an internal error occurred "
        + "during the execution of the MontiFun tool: " + t);
  }

  /**
   * Runs once, such that the classes used are loaded (and partially compiled)
   */
  protected void warmUp() throws IOException {
    Path model = Files.createTempFile("montifun-warmup", "." + MontiFunTool.MODEL_FILE_EXT);
    try {
      Files.writeString(model, "montifun warmup { int x = 1 + 2; int inc(int a) = a + 1; }");
      run(Kind.TOOL, List.of("-i", model.toString(), "-c"));
      run(Kind.REPL, List.of(IMPORT + model, "inc(x)"));
    }
    finally {
      Files.deleteIfExists(model);
    }
  }

  // encoding of strings, shared by the server and the worker

  public static void writeString(DataOutputStream out, String s) throws IOException {
    byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
    out.writeInt(bytes.length);
    out.write(bytes);
  }

  public static String readString(DataInputStream in) throws IOException {
    byte[] bytes = new byte[in.readInt()];
    in.readFully(bytes);
    return new String(bytes, StandardCharsets.UTF_8);
  }

}
