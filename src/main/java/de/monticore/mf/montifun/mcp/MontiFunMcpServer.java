// (c) https://github.com/MontiCore/monticore
package de.monticore.mf.montifun.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.monticore.mf.montifun.MontiFunTool;
import de.monticore.mf.montifun.mcp.MontiFunMcpWorker.Kind;
import de.se_rwth.commons.mcp.McpHttpServer;
import de.se_rwth.commons.mcp.ToolHandler;
import de.se_rwth.commons.mcp.ToolResult;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static de.se_rwth.commons.mcp.SchemaUtil.objectSchema;
import static de.se_rwth.commons.mcp.SchemaUtil.optionalString;
import static de.se_rwth.commons.mcp.SchemaUtil.properties;
import static de.se_rwth.commons.mcp.SchemaUtil.stringProperty;

/**
 * MCP server exposing the functionality of the {@link MontiFunTool}.
 * Tools that work on a model accept it either as model text ({@code model})
 * or as a path to a model file ({@code file}).
 * <p>
 * The command line tool runs in a separate, warm JVM (s. {@link MontiFunMcpWorker}).
 * If a tool call does not finish in time
 * or the JVM exits (e.g., {@code System.exit}),
 * the JVM is replaced by a new one.
 * Thus, models that do not terminate (or crash the JVM) do not affect the server.
 * <p>
 * Note: AI generated code (except 1-2 descriptions).
 * Don't bother editing it manually.
 */
public class MontiFunMcpServer extends McpHttpServer {

  protected static final Pattern ANSI_COLORS = Pattern.compile("\u001B\\[[;\\d]*m");

  protected final MontiFunTool tool;

  /**
   * time after which a tool call is aborted,
   * unless the call sets a time limit itself
   */
  protected final Duration defaultTimeout;

  /**
   * the JVM running the command line tool, s. {@link MontiFunMcpWorker}
   */
  protected Process worker;

  protected DataOutputStream toWorker;

  protected DataInputStream fromWorker;

  protected boolean workerReady;

  public MontiFunMcpServer(MontiFunTool tool) {
    this(tool, Duration.ofSeconds(30));
  }

  public MontiFunMcpServer(MontiFunTool tool, Duration defaultTimeout) {
    this.tool = checkNotNull(tool);
    this.defaultTimeout = checkNotNull(defaultTimeout);
    checkArgument(defaultTimeout.isPositive());

    addTool("check_montifun",
        """
            Parses a MontiFun model, \
            builds its symbol table, \
            and checks all context conditions. \
            Returns all errors and warnings found.""",
        modelSchema(true),
        this::check
    );

    addTool("pretty_print_montifun",
        """
            Parses a MontiFun model and returns it pretty printed. \
            Context conditions are not checked (use check_montifun).""",
        modelSchema(false),
        this::prettyPrint
    );

    addTool("generate_java_montifun",
        """
            Generates Java code from a MontiFun model (alpha), \
            if it is well-formed (s. check_montifun), \
            and returns the generated Java files. \
            The generated code requires the MontiCore Java runtime \
            (de.monticore:javagen-runtime).""",
        modelSchema(true),
        this::generateJava
    );

    addTool("evaluate_montifun",
        """
            Evaluates inputs in the MontiFun interpreter (REPL), \
            one after another, and returns the REPL's output, \
            in which each input follows a prompt '> ' \
            and is followed by its output. \
            An input is an expression (e.g. 'fib(6)'), \
            a function declaration (e.g. 'int inc(int x) = x + 1;'), \
            a constant declaration (e.g. 'int x = 2;') \
            or an import of a Java class (e.g. 'import java.lang.Math;'). \
            Optionally, the constants and functions \
            of a MontiFun model ('model' or 'file') are loaded first. \
            The interpreter is a prototype \
            and does not sandbox the evaluation. \
            Evaluations not finishing in time are aborted, \
            the time limit can be increased using 'timeout'.""",
        evaluateSchema(),
        this::evaluate
    );
  }

  @Override
  public String getServerName() {
    return "montifun";
  }

  @Override
  public String getServerVersion() {
    // todo: replace with a normal getter of our tools, currently not existing
    PrintStream originalOut = System.out;
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8)) {
      System.setOut(capture);
      tool.printVersion();
    }
    finally {
      System.setOut(originalOut);
    }
    return output.toString(StandardCharsets.UTF_8).strip();
  }

  @Override
  public String getInstructions() {
    return """
        Tools for MontiFun, a functional language \
        built on MontiCore expressions \
        (OCL, lambda, set and optional expressions). \
        Model files end with '.mfun'. \
        Types of constants and functions may be omitted and are inferred. \
        Example model:
        package examples;
        
        montifun Basics {
          int int1 = 41 + 1;
          List<int> odds = [x | x in { 1 .. 5 }, x % 2 == 1];
          Set<int> set1 = Set{1..5};
          int fib(int n) = n < 2 ? n : fib(n - 1) + fib(n - 2);
          <T> List<T> asList(T t) = [t];
        }""";
  }

  @Override
  public void start(String address) throws IOException {
    super.start(address);
    // warm up the worker before the first tool call
    startWorker();
  }

  @Override
  public void stop() {
    super.stop();
    stopWorker();
  }

  // schemas

  protected JsonObject modelSchema(boolean withSymbolPath) {
    if (withSymbolPath) {
      return objectSchema(
          properties(
              "model", stringProperty("The MontiFun model as text"),
              "file", stringProperty(
                  "Path to a MontiFun model file (.mfun), alternative to 'model'"
              ),
              "path", stringProperty(
                  "Directory in which symbol files of imported models (*.*sym) are searched. "
                      + "Defaults to the server's working directory."
              ),
              "timeout", timeoutSchema()
          )
      );
    }
    return objectSchema(
        properties(
            "model", stringProperty("The MontiFun model as text"),
            "file", stringProperty(
                "Path to a MontiFun model file (.mfun), alternative to 'model'"
            ),
            "timeout", timeoutSchema()
        )
    );
  }

  protected JsonObject evaluateSchema() {
    JsonObject inputs = new JsonObject();
    inputs.addProperty("type", "array");
    inputs.addProperty(
        "description",
        "The inputs to evaluate in order; later inputs can use earlier declarations"
    );
    JsonObject item = new JsonObject();
    item.addProperty("type", "string");
    inputs.add("items", item);
    return objectSchema(
        properties(
            "inputs", inputs,
            "model", stringProperty(
                "Optional MontiFun model as text "
                    + "whose constants and functions are loaded before evaluating the inputs"
            ),
            "file", stringProperty(
                """
                    Optional path to a MontiFun model file (.mfun) \
                    whose constants and functions are loaded before evaluating the inputs, \
                    alternative to 'model'"""
            ),
            "timeout", timeoutSchema()
        ),
        "inputs"
    );
  }

  protected JsonObject timeoutSchema() {
    JsonObject timeout = new JsonObject();
    timeout.addProperty("type", "number");
    timeout.addProperty("exclusiveMinimum", 0);
    timeout.addProperty(
        "description",
        "Time limit in seconds, after which the call is aborted. "
            + "Defaults to " + formatSeconds(defaultTimeout) + "."
    );
    return timeout;
  }

  // tools

  protected ToolResult check(JsonObject args) throws IOException, InterruptedException {
    ToolResult result = runOnModel(args, true, Kind.TOOL,
        file -> cliArgs(args, file.orElseThrow(), "-c")
    );
    if (!result.isError() && result.text().isEmpty()) {
      return ToolResult.ok("The model is well-formed.");
    }
    return result;
  }

  protected ToolResult generateJava(JsonObject args) throws IOException, InterruptedException {
    Path outputDir = Files.createTempDirectory("montifun-mcp-gen");
    try {
      ToolResult result = runOnModel(args, true, Kind.TOOL,
          file -> cliArgs(args, file.orElseThrow(), "-gen", outputDir.toString())
      );
      if (result.isError()) {
        return result;
      }
      StringBuilder java = new StringBuilder(result.text());
      try (Stream<Path> files = Files.walk(outputDir)) {
        for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
          String name = outputDir.relativize(file).toString().replace(File.separatorChar, '/');
          java.append("\n\n// File: ").append(name).append("\n")
              .append(compactBlankLines(Files.readString(file)));
        }
      }
      return ToolResult.ok(java.toString().strip());
    }
    finally {
      deleteRecursively(outputDir);
    }
  }

  protected ToolResult prettyPrint(JsonObject args) throws IOException, InterruptedException {
    return runOnModel(args, true, Kind.TOOL,
        file -> List.of("-pp", "-i", file.orElseThrow())
    );
  }

  protected ToolResult evaluate(JsonObject args) throws IOException, InterruptedException {
    List<String> inputs = requiredStringArray(args, "inputs");
    return runOnModel(args, false, Kind.REPL,
        file -> file.map(f -> concat(List.of(MontiFunMcpWorker.IMPORT + f), inputs))
            .orElse(inputs)
    );
  }

  // helpers

  /**
   * Runs the worker
   * on the model given either as text ({@code model}) or as file ({@code file}).
   *
   * @param modelRequired whether exactly one of {@code model} and {@code file} has to be given
   * @param kind          the kind of the worker's run
   * @param values        the values of the worker's request, given the model file (if any)
   * @return the output of the run,
   *     which is an error if the run failed or did not finish in time
   */
  protected ToolResult runOnModel(JsonObject args, boolean modelRequired, Kind kind,
      Function<Optional<String>, List<String>> values)
      throws IOException, InterruptedException {
    String model = optionalString(args, "model");
    String file = optionalString(args, "file");
    if (model != null && file != null) {
      throw new ToolHandler.InvalidParamsException(
          "Only one of the arguments 'model' or 'file' may be given"
      );
    }
    if (modelRequired && model == null && file == null) {
      throw new ToolHandler.InvalidParamsException(
          "Exactly one of the arguments 'model' or 'file' is required"
      );
    }
    Duration timeout = readTimeout(args);

    // todo: would be neat if the tool could just get the models piped (currently too low of a priority)
    Path tempDir = Files.createTempDirectory("montifun-mcp");
    Path modelFile = tempDir.resolve("model." + MontiFunTool.MODEL_FILE_EXT);
    try {
      if (model != null) {
        Files.writeString(modelFile, model);
        file = modelFile.toString();
      }
      ToolResult result = runInWorker(kind, values.apply(Optional.ofNullable(file)), timeout);
      String text = result.text()
          // hide the location of the temporary model file
          .replace(tempDir + File.separator, "")
          .replace("\r\n", "\n");
      text = ANSI_COLORS.matcher(text).replaceAll("");
      return new ToolResult(text.strip(), result.isError());
    }
    finally {
      Files.deleteIfExists(modelFile);
      Files.deleteIfExists(tempDir);
    }
  }

  /**
   * Runs the worker, s. {@link MontiFunMcpWorker}.
   * If the run does not finish in time or exits the JVM,
   * the worker is replaced.
   */
  protected synchronized ToolResult runInWorker(Kind kind, List<String> values,
      Duration timeout) throws IOException, InterruptedException {
    if (worker == null || !worker.isAlive()) {
      restartWorker();
    }
    if (!workerReady) {
      // the time limit is only for the tool call, not for starting the JVM
      fromWorker.readBoolean();
      workerReady = true;
    }
    writeRequest(toWorker, kind, values);
    DataInputStream results = fromWorker;
    FutureTask<ToolResult> result = new FutureTask<>(() -> readResult(results));
    Thread reader = new Thread(result, "montifun-mcp-result-reader");
    reader.setDaemon(true);
    reader.start();
    try {
      return result.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }
    catch (TimeoutException e) {
      restartWorker();
      return ToolResult.error(
          "Aborted, as the MontiFun tool did not finish "
              + "within " + formatSeconds(timeout) + " seconds. "
              + "The time limit can be increased using the argument 'timeout'."
      );
    }
    catch (ExecutionException e) {
      // the JVM exited, e.g., by System.exit
      int exitCode = worker.waitFor();
      restartWorker();
      return ToolResult.error(
          "The MontiFun tool terminated its JVM (exit code " + exitCode + ")."
      );
    }
  }

  protected void writeRequest(DataOutputStream toWorker, Kind kind, List<String> values)
      throws IOException {
    MontiFunMcpWorker.writeString(toWorker, kind.name());
    toWorker.writeInt(values.size());
    for (String value : values) {
      MontiFunMcpWorker.writeString(toWorker, value);
    }
    toWorker.flush();
  }

  /**
   * @return the output of the run,
   *     which is an error if the run did not succeed
   */
  protected ToolResult readResult(DataInputStream fromWorker) throws IOException {
    boolean ok = fromWorker.readBoolean();
    return new ToolResult(MontiFunMcpWorker.readString(fromWorker), !ok);
  }

  /**
   * @return the class of the worker, s. {@link MontiFunMcpWorker}
   */
  protected Class<? extends MontiFunMcpWorker> getWorkerClass() {
    return MontiFunMcpWorker.class;
  }

  protected List<String> getWorkerCommand() {
    return List.of(
        Paths.get(System.getProperty("java.home"), "bin", "java").toString(),
        // JVM messages must not interfere with the results on stdout
        "-Xlog:disable",
        "-Xlog:all=warning:stderr",
        "-cp", System.getProperty("java.class.path"),
        MontiFunMcpWorker.class.getName(),
        getWorkerClass().getName(),
        tool.getClass().getName()
    );
  }

  protected void startWorker() throws IOException {
    worker = new ProcessBuilder(getWorkerCommand())
        .redirectError(ProcessBuilder.Redirect.INHERIT)
        .start();
    toWorker = new DataOutputStream(new BufferedOutputStream(worker.getOutputStream()));
    fromWorker = new DataInputStream(new BufferedInputStream(worker.getInputStream()));
    workerReady = false;
  }

  protected void stopWorker() {
    if (worker != null) {
      worker.destroyForcibly();
      worker = null;
    }
  }

  protected void restartWorker() throws IOException {
    stopWorker();
    startWorker();
  }

  protected Duration readTimeout(JsonObject args) {
    JsonElement element = args == null ? null : args.get("timeout");
    if (element == null || element.isJsonNull()) {
      return defaultTimeout;
    }
    if (!element.isJsonPrimitive()
        || !element.getAsJsonPrimitive().isNumber()
        || element.getAsDouble() <= 0) {
      throw new ToolHandler.InvalidParamsException(
          "Argument 'timeout' must be a positive number of seconds"
      );
    }
    return Duration.ofMillis(Math.max(1, (long) (element.getAsDouble() * 1000)));
  }

  /**
   * @return the arguments of the command line tool:
   *     the options, the symbol path (if given), and the model file as input
   */
  protected List<String> cliArgs(JsonObject args, String file, String... options) {
    List<String> cliArgs = new ArrayList<>(List.of(options));
    String path = optionalString(args, "path");
    if (path != null) {
      cliArgs.addAll(List.of("-p", path));
    }
    cliArgs.addAll(List.of("-i", file));
    return cliArgs;
  }

  /**
   * @return the text without trailing whitespace in lines
   *     and without multiple consecutive blank lines
   */
  protected String compactBlankLines(String text) {
    return text.replace("\r\n", "\n")
        .replaceAll("(?m)[ \t]+$", "")
        .replaceAll("\n{3,}", "\n\n");
  }

  /**
   * Deletes the directory and its contents, as far as possible
   */
  protected void deleteRecursively(Path dir) throws IOException {
    try (Stream<Path> paths = Files.walk(dir)) {
      paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
    }
  }

  protected List<String> concat(List<String> list, List<String> more) {
    List<String> result = new ArrayList<>(list);
    result.addAll(more);
    return result;
  }

  protected String formatSeconds(Duration duration) {
    return BigDecimal.valueOf(duration.toMillis(), 3).stripTrailingZeros().toPlainString();
  }

  protected List<String> requiredStringArray(JsonObject args, String name) {
    JsonElement element = args == null ? null : args.get(name);
    if (element == null || element.isJsonNull()) {
      throw new ToolHandler.InvalidParamsException(
          "Missing required argument '" + name + "'"
      );
    }
    List<String> result = new ArrayList<>();
    if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
      result.add(element.getAsString());
      return result;
    }
    if (!element.isJsonArray()) {
      throw new ToolHandler.InvalidParamsException(
          "Argument '" + name + "' must be an array of strings"
      );
    }
    JsonArray array = element.getAsJsonArray();
    for (JsonElement e : array) {
      if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
        throw new ToolHandler.InvalidParamsException(
            "Argument '" + name + "' must be an array of strings"
        );
      }
      result.add(e.getAsString());
    }
    return result;
  }

}
