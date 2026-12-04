// (c) https://github.com/MontiCore/monticore
package de.monticore.mf.montifun.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.monticore.mf.AbstractTest;
import de.monticore.mf.montifun.MontiFunTool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Paths;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MCP server tests.
 * <p>
 * Note: AI generated code (except 1-2 descriptions).
 * Don't bother editing it manually.
 */
@Timeout(60)
public class MontiFunMcpServerTest extends AbstractTest {

  /**
   * JSON-RPC 2.0 error code "Invalid params",
   * returned by the server for invalid tool arguments
   * (s. {@link de.se_rwth.commons.mcp.ToolHandler.InvalidParamsException})
   */
  protected static final int INVALID_PARAMS = -32602;

  protected MontiFunMcpServer server;

  protected HttpClient client;

  protected int nextId = 1;

  @Override
  @BeforeEach
  public void setup() {
    super.setup();
    server = new MontiFunMcpServer(new MontiFunTool());
    try {
      server.start("0");
    }
    catch (Exception e) {
      throw new IllegalStateException(e);
    }
    client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  }

  @AfterEach
  public void tearDown() {
    server.stop();
  }

  @Test
  public void testCheck() throws Exception {
    // the example model given to the agents
    String instructions = server.getInstructions();
    JsonObject valid = callTool("check_montifun",
        args("model", instructions.substring(instructions.indexOf("package")))
    );
    assertFalse(isError(valid), text(valid));
    assertEquals("The model is well-formed.", text(valid));

    JsonObject invalid = callTool("check_montifun",
        args("model", "montifun m { int x = \"s\"; }")
    );
    assertTrue(isError(invalid), text(invalid));
    assertTrue(text(invalid).contains("model.mfun:1:13"), text(invalid));
    // the finding of the CoCo ConstantDeclarationWithCorrectTypes
    assertTrue(text(invalid).contains("0xFD007"), text(invalid));
    // the temporary model file is hidden
    assertFalse(text(invalid).contains("montifun-mcp"), text(invalid));
  }

  @Test
  public void testPrettyPrint() throws Exception {
    JsonObject result = callTool("pretty_print_montifun",
        args("file", Paths.get(RELATIVE_VALID_MODEL_PATH, "constants.mfun").toString())
    );
    assertFalse(isError(result), text(result));
    assertTrue(text(result).contains("int int1=41+1;"), text(result));
  }

  @Test
  public void testEvaluate() throws Exception {
    JsonObject args = args(
        "model", "montifun m { int fib(int n) = n < 2 ? n : fib(n - 1) + fib(n - 2); }"
    );
    args.add("inputs", inputs("int y = fib(10) + 1;", "y * 2"));
    JsonObject result = callTool("evaluate_montifun", args);
    assertFalse(isError(result), text(result));
    assertTrue(text(result).contains("y : int = 56"), text(result));
    assertTrue(text(result).endsWith("> y * 2\n112"), text(result));

    JsonObject error = callTool("evaluate_montifun", inputsArgs("undefinedVariable + 1"));
    assertTrue(isError(error), text(error));
  }

  @Test
  public void testAbortAndExitReplaceWorker() throws Exception {
    // in rare circumstances, this might run into an out-of-memory exception
    // but that has not been tried out.
    JsonObject endless = inputsArgs("int f(int n) = f(n) + 1;", "f(1)");
    endless.addProperty("timeout", 1);
    JsonObject aborted = callTool("evaluate_montifun", endless);
    assertTrue(isError(aborted), text(aborted));
    assertTrue(text(aborted).contains("within 1 seconds"), text(aborted));
    assertStillUsable();

    JsonObject exited = callTool("evaluate_montifun",
        inputsArgs("import java.lang.System;", "System.exit(3)")
    );
    assertTrue(isError(exited), text(exited));
    assertTrue(text(exited).contains("exit code 3"), text(exited));
    assertStillUsable();
  }

  @Test
  public void testInvalidArguments() throws Exception {
    JsonObject invalidTimeout = args("model", "montifun m { }");
    invalidTimeout.addProperty("timeout", -1);
    for (JsonObject args : new JsonObject[] { new JsonObject(), invalidTimeout }) {
      JsonObject response = request("tools/call", toolCall("check_montifun", args));
      assertEquals(INVALID_PARAMS, response.getAsJsonObject("error").get("code").getAsInt());
    }
  }

  // helpers

  protected void assertStillUsable() throws Exception {
    JsonObject result = callTool("evaluate_montifun", inputsArgs("1 + 1"));
    assertFalse(isError(result), text(result));
    assertTrue(text(result).endsWith("> 1 + 1\n2"), text(result));
  }

  protected JsonObject args(String name, String value) {
    JsonObject args = new JsonObject();
    args.addProperty(name, value);
    return args;
  }

  protected JsonArray inputs(String... inputs) {
    JsonArray array = new JsonArray();
    for (String input : inputs) {
      array.add(input);
    }
    return array;
  }

  protected JsonObject inputsArgs(String... inputs) {
    JsonObject args = new JsonObject();
    args.add("inputs", inputs(inputs));
    return args;
  }

  protected JsonObject toolCall(String name, JsonObject arguments) {
    JsonObject params = new JsonObject();
    params.addProperty("name", name);
    params.add("arguments", arguments);
    return params;
  }

  protected JsonObject callTool(String name, JsonObject arguments) throws Exception {
    JsonObject response = request("tools/call", toolCall(name, arguments));
    assertTrue(response.has("result"), response.toString());
    return response.getAsJsonObject("result");
  }

  protected boolean isError(JsonObject result) {
    return result.has("isError") && result.get("isError").getAsBoolean();
  }

  protected String text(JsonObject result) {
    StringBuilder text = new StringBuilder();
    result.getAsJsonArray("content").forEach(
        c -> text.append(c.getAsJsonObject().get("text").getAsString())
    );
    return text.toString();
  }

  protected JsonObject request(String method, JsonObject params) throws Exception {
    JsonObject request = new JsonObject();
    request.addProperty("jsonrpc", "2.0");
    request.addProperty("id", nextId++);
    request.addProperty("method", method);
    request.add("params", params);
    HttpResponse<String> response = client.send(
        HttpRequest.newBuilder(URI.create(server.getUrl()))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .POST(HttpRequest.BodyPublishers.ofString(request.toString()))
            .build(),
        HttpResponse.BodyHandlers.ofString()
    );
    assertEquals(200, response.statusCode(), response.body());
    return JsonParser.parseString(response.body()).getAsJsonObject();
  }

}
