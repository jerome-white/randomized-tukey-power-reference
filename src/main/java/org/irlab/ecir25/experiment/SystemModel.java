package org.irlab.ecir25.experiment;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.irlab.ecir25.models.ProbabilityModel;
import org.irlab.ecir25.nhst.*;
import org.jblas.DoubleMatrix;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.*;

public class SystemModel {
  private final ProbabilityModel model;
  private final int numberOfSimulationsPerSystem;
  private final int threads;
  private final String runPath;

  public SystemModel(int numberOfSimulationsPerSystem, int threads, ProbabilityModel model, String runPath) {
    this.numberOfSimulationsPerSystem = numberOfSimulationsPerSystem;
    this.threads = threads;
    this.model = model;
    this.runPath = runPath;
  }

  public void fitSystem() {
    model.learnProbabilities(runPath);
  }

  public double[][] compareUnderProbabilisticModel(int queries, int numberOfSystems, double es, double alpha,
                                                   int number_of_tests) {
    return compareUnderProbabilisticModel(queries, numberOfSystems, es, alpha, number_of_tests, null);
  }

  // seed: the seed of this run, cell size and step, from which each
  // simulation's generator is derived; null draws as the published code does.
  public double[][] compareUnderProbabilisticModel(int queries, int numberOfSystems, double es, double alpha,
                                                   int number_of_tests, Long seed) {
    try {
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      List<Future<Simulation>> futures = submit(pool, queries, numberOfSystems, es, alpha, seed, true);
      double[][] results = collect(futures, number_of_tests, numberOfSimulationsPerSystem);

      pool.shutdown();
      pool.awaitTermination(5, TimeUnit.MINUTES);
      pool.close();
      return results;
    } catch (InterruptedException e) {
      throw new RuntimeException(e);
    }
  }

  // Submit this run's simulations for one cell size and step to a pool the
  // caller owns, so that many runs and steps can share one queue.
  // tukey: whether to run the randomized Tukey HSD; when it is not run, its
  // decision is NOT_COMPUTED and its p-values null.
  public List<Future<Simulation>> submit(ExecutorService pool, int queries, int numberOfSystems,
                                         double es, double alpha, Long seed, boolean tukey) {
    List<Future<Simulation>> futures = new ArrayList<>();
    for (int i = 0; i < numberOfSimulationsPerSystem; i++) {
      Random rng = seed == null ? null : new Random(Seeds.derive(seed, i));
      futures.add(pool.submit(new CompareTestsThread(model, i, queries, numberOfSystems, es, alpha, rng, tukey)));
    }
    return futures;
  }

  // Wait for submitted simulations and arrange their decisions by test.
  public static double[][] collect(List<Future<Simulation>> futures, int number_of_tests, int simulations) {
    return decisions(await(futures), number_of_tests, simulations);
  }

  // Wait for submitted simulations.
  static List<Simulation> await(List<Future<Simulation>> futures) {
    try {
      List<Simulation> simulations = new ArrayList<>();
      for (Future<Simulation> future : futures) {
        simulations.add(future.get());
      }
      return simulations;
    } catch (ExecutionException | InterruptedException e) {
      throw new RuntimeException(e);
    }
  }

  // The simulations' decisions, by test then simulation.
  static double[][] decisions(List<Simulation> simulations, int number_of_tests, int count) {
    double[][] results = new double[number_of_tests][count];
    for (Simulation simulation : simulations) {
      for (int i = 0; i < number_of_tests; i++) {
        results[i][simulation.index] = simulation.decisions[i];
      }
    }
    return results;
  }

  private static class CompareTestsThread implements Callable<Simulation> {
    private final Logger LOG = LogManager.getLogger();

    private final ProbabilityModel model;
    private final int i;
    private final int queries;
    private final int numberOfSystems;
    private final double es;
    private final double alpha;
    private final Random rng;
    private final boolean tukey;

    public CompareTestsThread(ProbabilityModel model, int i, int queries, int numberOfSystems, double es,
                              double alpha, Random rng, boolean tukey) {
      this.model = model;
      this.i = i;
      this.queries = queries;
      this.numberOfSystems = numberOfSystems;
      this.es = es;
      this.alpha = alpha;
      this.rng = rng;
      this.tukey = tukey;
    }

    @Override
    public Simulation call() {
      try {

        int posFitted = (numberOfSystems / 2) + 1;
        int limit = numberOfSystems - posFitted;
        int upperLimit;
        if (numberOfSystems % 2 == 0) {
          upperLimit = limit + 1;
        } else {
          upperLimit = limit;
        }

        int[] shifts = new int[limit + upperLimit + 1];
        double[][] scoresBySystem = new double[shifts.length][];
        int[] topics = null;
        DoubleMatrix scoreMatrix = null;
        for (int i = -limit; i <= upperLimit; i++) {
          double[][] sampled = model.sampleMetricWithTopics(i * es, queries, queries, rng);
          double[] scores = sampled[1];
          shifts[i + limit] = i;
          scoresBySystem[i + limit] = scores;
          if (topics == null) {
            topics = new int[sampled[0].length];
            for (int t = 0; t < topics.length; t++) {
              topics[t] = (int) sampled[0][t];
            }
          }
          if (scoreMatrix == null) {
            scoreMatrix = new DoubleMatrix(scores);
          } else {
            scoreMatrix = DoubleMatrix.concatHorizontally(scoreMatrix, new DoubleMatrix(scores));
          }
        }

        double[] unadjustedTTestPValues = new UnadjustedTTest().test(scoreMatrix);
        int unadjustedTTestRejected = 0;
        for (double pvalue : unadjustedTTestPValues) {
          if (pvalue <= alpha) unadjustedTTestRejected++;
        }
        int unadjustedTTestError = computeMetric(unadjustedTTestPValues.length, unadjustedTTestRejected, es);

        double[] bonferroniTTestPValues = new BonferroniCorrection().correct(unadjustedTTestPValues, alpha);
        int bonferroniTTestRejected = 0;
        for (double pvalue : bonferroniTTestPValues) {
          if (pvalue <= alpha) bonferroniTTestRejected++;
        }
        int bonferroniTTestError = computeMetric(bonferroniTTestPValues.length, bonferroniTTestRejected, es);

        double[] holmTTestPValues = new HolmCorrection().correct(unadjustedTTestPValues, alpha);
        int holmTTestRejected = 0;
        for (double pvalue : holmTTestPValues) {
          if (pvalue <= alpha) holmTTestRejected++;
        }
        int holmTTestError = computeMetric(holmTTestPValues.length, holmTTestRejected, es);

        double[] bhTTestPValues = new BHCorrection().correct(unadjustedTTestPValues, alpha);
        int bhTTestRejected = 0;
        for (double pvalue : bhTTestPValues) {
          if (pvalue <= alpha) bhTTestRejected++;
        }
        int bhTTestError = computeMetric(bhTTestPValues.length, bhTTestRejected, es);

        double[] byTTestPvalues = new BYCorrection().correct(unadjustedTTestPValues, alpha);
        int byTTestRejected = 0;
        for (double pvalue : byTTestPvalues) {
          if (pvalue <= alpha) byTTestRejected++;
        }
        int byTTestError = computeMetric(byTTestPvalues.length, byTTestRejected, es);

        double[] tukeyPvalues = null;
        int tukeyError = Simulation.NOT_COMPUTED;
        if (tukey) {
          tukeyPvalues = new RandomisedTukeyHSD(100_000, rng).test(scoreMatrix);
          int tukeyRejected = 0;
          for (double pvalue : tukeyPvalues) {
            if (pvalue <= alpha) tukeyRejected++;
          }
          tukeyError = computeMetric(tukeyPvalues.length, tukeyRejected, es);
        }

        double[] unadjustedWilcoxonPValues = new UnadjustedWilcoxon().test(scoreMatrix);
        int unadjustedWilcoxonRejected = 0;
        for (double pvalue : unadjustedWilcoxonPValues) {
          if (pvalue <= alpha) unadjustedWilcoxonRejected++;
        }
        int unadjustedWilcoxonError = computeMetric(unadjustedWilcoxonPValues.length, unadjustedWilcoxonRejected, es);

        double[] boferroniWilcoxonPValues = new BonferroniCorrection().correct(unadjustedWilcoxonPValues, alpha);
        int bonferroniWilcoxonRejected = 0;
        for (double pvalue : boferroniWilcoxonPValues) {
          if (pvalue <= alpha) bonferroniWilcoxonRejected++;
        }
        int bonferroniWilcoxonError = computeMetric(boferroniWilcoxonPValues.length, bonferroniWilcoxonRejected, es);

        double[] holmWilcoxonPValues = new HolmCorrection().correct(unadjustedWilcoxonPValues, alpha);
        int holmWilcoxonRejected = 0;
        for (double pvalue : holmWilcoxonPValues) {
          if (pvalue <= alpha) holmWilcoxonRejected++;
        }
        int holmWilcoxonError = computeMetric(holmWilcoxonPValues.length, holmWilcoxonRejected, es);

        double[] bhWilcoxonPValues = new BHCorrection().correct(unadjustedWilcoxonPValues, alpha);
        int bhWilcoxonRejected = 0;
        for (double pvalue : bhWilcoxonPValues) {
          if (pvalue <= alpha) bhWilcoxonRejected++;
        }
        int bhWilcoxonError = computeMetric(bhWilcoxonPValues.length, bhWilcoxonRejected, es);

        double[] byWilcoxonPValues = new BYCorrection().correct(unadjustedWilcoxonPValues, alpha);
        int byWilcoxonRejected = 0;
        for (double pvalue : byWilcoxonPValues) {
          if (pvalue <= alpha) byWilcoxonRejected++;
        }
        int byWilcoxonError = computeMetric(byWilcoxonPValues.length, byWilcoxonRejected, es);

        double[] anovapvalues = new TwoWayANOVA().test(scoreMatrix);
        int anovaRejected = 0;
        for (double pvalue : anovapvalues) {
          if (pvalue <= alpha) anovaRejected++;
        }
        int anovaError = computeMetric(anovapvalues.length, anovaRejected, es);

        Map<String, double[]> pvalues = new LinkedHashMap<>();
        pvalues.put("ttest", unadjustedTTestPValues);
        pvalues.put("wilcoxon", unadjustedWilcoxonPValues);
        pvalues.put("anova", anovapvalues);
        pvalues.put("tukey", tukeyPvalues);

        return new Simulation(i,
                       new int[] { unadjustedTTestError,
                                   bonferroniTTestError,
                                   holmTTestError,
                                   bhTTestError,
                                   byTTestError,
                                   tukeyError,
                                   unadjustedWilcoxonError,
                                   bonferroniWilcoxonError,
                                   holmWilcoxonError,
                                   bhWilcoxonError,
                                   byWilcoxonError,
                                   anovaError },
                       topics,
                       shifts,
                       scoresBySystem,
                       pvalues);
      } catch (Exception e) {
        LOG.warn("Failed to simulate comparison, including all p-values 1", e);
        return new Simulation(i, new int[] { 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1 }, null, null, null, null);
      }
    }

    private int computeMetric(int numHypotheses, int rejected, double es) {
      if (es == 0) {
        return rejected > 0 ? 1 : 0;
      } else {
        return numHypotheses == rejected ? 1 : 0;
      }
    }
  }
}
