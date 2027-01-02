package org.irlab.ecir25.experiment;

import org.apache.commons.cli.CommandLine;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.irlab.ecir25.metric.MetricEnum;
import org.irlab.ecir25.models.ProbabilityModel;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;


public class ExperimentCompareTests {

  private static final Logger LOG = LogManager.getLogger();

  // Patched (randomized-tukey-power #18): the grid is read from system
  // properties, whose defaults are the values published at e6bcc5c.
  private static final int SIMULATIONS =
      Integer.getInteger("simulations", 1000);

  // The base seed, from the system property seed. Without it the
  // simulations are unseeded, as in the published code.
  private static final Long SEED = Long.getLong("seed");

  // Whether to write a record of every simulation (#5), from the system
  // property records. Without it nothing beyond the per-run files is
  // written, as in the published code.
  private static final boolean RECORDS = Boolean.getBoolean("records");

  // The significant digits of the records' scores and p-values, from the
  // system property records.digits.
  private static final int RECORD_DIGITS = Integer.getInteger("records.digits", 8);

  // Whether to run the randomized Tukey HSD, from the system property
  // tukey (default true). Without it, the per-run files hold NaN for it
  // and the records null.
  private static final boolean TUKEY = Boolean.parseBoolean(System.getProperty("tukey", "true"));

  // One run's simulations for one cell size and step, submitted to the
  // queue, and the file their results go to.
  private static final class Batch {
    final String runName;
    final double es;
    final List<Future<Simulation>> futures;

    Batch(String runName, double es, List<Future<Simulation>> futures) {
      this.runName = runName;
      this.es = es;
      this.futures = futures;
    }
  }

  public static void run(CommandLine args) {
    int THREADS = Runtime.getRuntime().availableProcessors();
    LOG.info("Running ExperimentCompareTests with {} threads", THREADS);
    // One queue for every simulation of a cell size: no thread waits for a
    // batch to finish before the next is started.
    ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    String collection = args.getOptionValue("c");
    Path runsPath = Path.of(args.getOptionValue("r"));
    Path qrelsPath = Path.of(args.getOptionValue("q"));
    Path outputFolderPath = Path.of(args.getOptionValue("o"));

    MetricEnum[] metrics =
        Arrays.stream(System.getProperty("metrics", "MAP,NDCG").split(","))
              .map(MetricEnum::valueOf)
              .toArray(MetricEnum[]::new);
    double[] alphas = new double[] { 0.05 };
    int[] samplesizes = intsProperty("topics", "10,30,50");
    int[] numbersOfSystems = intsProperty("systems", "3,5,10");
    double esStep =
        Double.parseDouble(System.getProperty("es.step", "0.005"));
    double esBound =
        Double.parseDouble(System.getProperty("es.bound", "0.255"));
    LOG.info("Grid: simulations {}, metrics {}, systems {}, topics {}, "
             + "es step {}, es bound {}, seed {}, records {} ({} digits), tukey {}",
             SIMULATIONS,
             Arrays.toString(metrics),
             Arrays.toString(numbersOfSystems),
             Arrays.toString(samplesizes),
             esStep,
             esBound,
             SEED,
             RECORDS,
             RECORD_DIGITS,
             TUKEY);
    // Checked before any simulation, so a wrong list stops the run at
    // once.
    Shifts.check(numbersOfSystems);
    for (int numberOfSystems : numbersOfSystems) {
      LOG.info("Shifts for {} systems: {}", numberOfSystems, Arrays.toString(Shifts.forSystems(numberOfSystems)));
    }

    for (MetricEnum metric : metrics) {
      for (double alpha : alphas) {
        for (int numberOfSystems : numbersOfSystems) {
          for (int sampleSize : samplesizes) {
            String folder = String.format("logreg_%s_alpha-%1.2f_%s_systems-%d_topics-%d_sims_%d",
                                          collection,
                                          alpha,
                                          metric,
                                          numberOfSystems,
                                          sampleSize,
                                          SIMULATIONS);
            Path experimentOutput = outputFolderPath.resolve(folder);
            experimentOutput.toFile().mkdir();

            String[] files = runsPath.toFile().list();

            // Fit every run's curves, on the queue.
            Map<String, Future<SystemModel>> fits = new LinkedHashMap<>();
            for (String runName : files) {
              String runPath = runsPath + File.separator + runName;
              fits.put(runName, pool.submit(() -> {
                SystemModel model = new SystemModel(SIMULATIONS,
                                                    THREADS,
                                                    new ProbabilityModel(qrelsPath, metric),
                                                    runPath);
                model.fitSystem();
                return model;
              }));
            }

            // Submit every run's simulations, for every step, to the queue.
            List<Batch> batches = new ArrayList<>();
            int number_of_tests = 12;
            for (String runName : files) {
              LOG.info("PROCESSING {} from {} with metric {}, sample size {}, and number of systems {}",
                       runName,
                       collection,
                       metric,
                       sampleSize,
                       numberOfSystems);
              SystemModel systemModel = await(fits.get(runName));

              for (double es = 0.00d; es <= esBound; es += esStep) {
                boolean created = createResultsFile(experimentOutput, runName, es);

                if (!created) {
                  LOG.warn("SKIPPING {} from TREC-{} with metric {}, sample size {}, number of systems {} and es {}",
                           runName,
                           collection,
                           metric,
                           sampleSize,
                           numberOfSystems,
                           es);
                  continue;
                }

                LOG.info("COMPUTING {} from TREC-{} with metric {}, sample size {}, number of systems {} and es {}",
                         runName,
                         collection,
                         metric,
                         sampleSize,
                         numberOfSystems,
                         es);

                // The step is named as in the output file's name, so the
                // accumulated rounding of es does not change the seed.
                Long seed = SEED == null ? null
                    : Seeds.derive(SEED, metric.name(), String.format("%.2f", alpha), numberOfSystems, sampleSize,
                                   runName, String.format("%.3f", es));
                batches.add(new Batch(runName,
                                      es,
                                      systemModel.submit(pool, sampleSize, numberOfSystems, es, alpha, seed, TUKEY)));
              }
            }

            // Write each batch's file as soon as its simulations are done,
            // and its records, one file per step for every run.
            Path recordsFolder = outputFolderPath.resolve("records")
                                                 .resolve(metric.name())
                                                 .resolve("systems-" + numberOfSystems)
                                                 .resolve("topics-" + sampleSize);
            Map<String, RecordWriter> writers = new LinkedHashMap<>();
            for (Batch batch : batches) {
              String runName = batch.runName;
              double es = batch.es;
              List<Simulation> simulations = SystemModel.await(batch.futures);
              double[][] results = SystemModel.decisions(simulations, number_of_tests, SIMULATIONS);
              if (RECORDS) {
                String step = String.format("%.3f", es);
                try {
                  RecordWriter writer = writers.get(step);
                  if (writer == null) {
                    writer = new RecordWriter(recordsFolder.resolve("step-" + step + ".jsonl.gz"), RECORD_DIGITS);
                    writers.put(step, writer);
                  }
                  for (Simulation simulation : simulations) {
                    writer.write(metric.name(), alpha, Double.parseDouble(step), runName, SEED, simulation);
                  }
                } catch (IOException e) {
                  throw new RuntimeException(e);
                }
              }
              {
                try (final PrintWriter writer = new PrintWriter(Files.newBufferedWriter(getTempOutputFile(
                    experimentOutput,
                    runName,
                    es), StandardOpenOption.CREATE, StandardOpenOption.APPEND))) {
                  writer.println(
                      "UnadjustedTTest\tBonferroniTTest\tHolmTTest\tBHTTest\tBYTTest\tTukey\tUnadjustedWilcoxon\tBonferroniWilcoxon\tHolmWilcoxon\tBHWilcoxon\tBYWilcoxon\tANOVA");
                  double[] power = new double[number_of_tests];

                  // A test that was not computed has no rate: NaN.
                  for (int j = 0; j < SIMULATIONS; j++) {
                    for (int k = 0; k < number_of_tests; k++) {
                      if (results[k][j] == Simulation.NOT_COMPUTED) {
                        power[k] = Double.NaN;
                      } else {
                        power[k] += results[k][j];
                      }
                    }
                  }

                  for (int i = 0; i < number_of_tests - 1; i++) {
                    writer.print(power[i] / SIMULATIONS);
                    writer.print("\t");
                  }
                  writer.print(power[number_of_tests - 1] / SIMULATIONS);
                  writer.println();
                  writer.flush();

                  Path outputFile = getOutputFile(experimentOutput, runName, es);
                  Path tempFile = getTempOutputFile(experimentOutput, runName, es);
                  Files.move(tempFile, outputFile, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException e) {
                  LOG.error("problem in experiments", e);
                }
              }
            }
            for (RecordWriter writer : writers.values()) {
              try {
                writer.close();
              } catch (IOException e) {
                throw new RuntimeException(e);
              }
            }
          }
        }
      }
    }
    pool.shutdown();
  }

  private static <T> T await(Future<T> future) {
    try {
      return future.get();
    } catch (ExecutionException | InterruptedException e) {
      throw new RuntimeException(e);
    }
  }

  private static int[] intsProperty(String name, String fallback) {
    return Arrays.stream(System.getProperty(name, fallback).split(","))
                 .mapToInt(Integer::parseInt)
                 .toArray();
  }

  private static boolean createResultsFile(Path outputFolder, String runFile, double es) {
    final Path outputPath = getOutputFile(outputFolder, runFile, es);
    final Path tempPath = getTempOutputFile(outputFolder, runFile, es);

    if (Files.exists(outputPath) || Files.exists(tempPath)) {
      return false;
    }

    try {
      Files.createFile(tempPath);
    } catch (IOException e) {
      return false;
    }

    return true;
  }

  private static String getOutputFilename(String runFile, double es) {
    return String.format("%s-es-%.3f.tsv", runFile, es);
  }

  private static Path getOutputFile(Path outputFolder, String runFile, double es) {
    final String filename = getOutputFilename(runFile, es);
    return outputFolder.resolve(filename);
  }

  private static Path getTempOutputFile(Path outputFolder, String runFile, double es) {
    final String filename = getOutputFilename(runFile, es);
    return outputFolder.resolve(filename.replace(".tsv", ".tmp"));
  }
}
