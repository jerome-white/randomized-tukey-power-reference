package org.irlab.ecir25.experiment;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * Writes simulation records as JSON Lines, gzipped: one JSON object per
 * line, one line per simulation (#5).
 *
 * Every line has the same keys: a value that is missing, such as the
 * p-values of a test that was not computed, is null, and so is a number
 * that is not finite, which JSON cannot hold.
 *
 * Scores and p-values are rounded to a given number of significant digits
 * (BigDecimal with a MathContext of that precision, half even), which
 * keeps the files about half the size at 8 digits.
 */
final class RecordWriter implements AutoCloseable {

  /** The twelve tests, in the order of the per-run files' columns. */
  static final String[] TESTS = { "UnadjustedTTest", "BonferroniTTest", "HolmTTest", "BHTTest", "BYTTest",
                                  "Tukey", "UnadjustedWilcoxon", "BonferroniWilcoxon", "HolmWilcoxon",
                                  "BHWilcoxon", "BYWilcoxon", "ANOVA" };

  private static final Gson GSON = new GsonBuilder().serializeNulls().create();

  private final Writer out;
  private final MathContext digits;

  /** Opens a new file, to hold numbers to the given significant digits; fails if it exists. */
  RecordWriter(Path file, int digits) throws IOException {
    this.digits = new MathContext(digits);
    Files.createDirectories(file.getParent());
    out = new BufferedWriter(new OutputStreamWriter(
        new GZIPOutputStream(Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)),
        StandardCharsets.UTF_8));
  }

  /** Writes one simulation's line. */
  void write(String metric, double alpha, double step, String run, Long seed, Simulation simulation)
      throws IOException {
    Map<String, Object> line = new LinkedHashMap<>();
    line.put("metric", metric);
    line.put("alpha", alpha);
    line.put("step", step);
    line.put("run", run);
    line.put("simulation", simulation.index);
    line.put("seed", seed == null ? null : seed.toString());
    line.put("topics", simulation.topics);
    line.put("scores", scores(simulation));
    line.put("pvalues", pvalues(simulation));
    line.put("authors", authors(simulation));
    out.write(GSON.toJson(line));
    out.write('\n');
  }

  @Override
  public void close() throws IOException {
    out.close();
  }

  private Map<String, Object> scores(Simulation simulation) {
    if (simulation.scores == null) {
      return null;
    }
    Map<String, Object> scores = new LinkedHashMap<>();
    String[] names = Shifts.names(simulation.shifts);
    for (int s = 0; s < names.length; s++) {
      scores.put(names[s], finite(simulation.scores[s]));
    }
    return scores;
  }

  private Map<String, Object> pvalues(Simulation simulation) {
    if (simulation.pvalues == null) {
      return null;
    }
    Map<String, Object> tests = new LinkedHashMap<>();
    for (Map.Entry<String, double[]> test : simulation.pvalues.entrySet()) {
      double[] values = test.getValue();
      if (values == null) {
        tests.put(test.getKey(), null);
        continue;
      }
      Map<String, Object> pairs = new LinkedHashMap<>();
      String[] names = Shifts.names(simulation.shifts);
      int k = 0;
      for (int a = 0; a < names.length; a++) {
        for (int b = a + 1; b < names.length; b++) {
          pairs.put(names[a] + "," + names[b], finite(values[k]));
          k++;
        }
      }
      tests.put(test.getKey(), pairs);
    }
    return tests;
  }

  private static Map<String, Object> authors(Simulation simulation) {
    Map<String, Object> authors = new LinkedHashMap<>();
    for (int t = 0; t < TESTS.length; t++) {
      Integer decision = null;
      if (t < simulation.decisions.length && simulation.decisions[t] != Simulation.NOT_COMPUTED) {
        decision = simulation.decisions[t];
      }
      authors.put(TESTS[t], decision);
    }
    return authors;
  }

  private Double finite(double value) {
    return Double.isFinite(value) ? new BigDecimal(value).round(digits).doubleValue() : null;
  }

  private List<Double> finite(double[] values) {
    List<Double> list = new ArrayList<>(values.length);
    for (double value : values) {
      list.add(finite(value));
    }
    return list;
  }
}
