package org.irlab.ecir25.experiment;

import java.util.Map;

/**
 * What one simulation produced: the decisions of the twelve tests, and the
 * data and raw p-values behind them, for the records (#5).
 *
 * A system has a shift multiplier i: its curves are the run's, with
 * weights scaled by 1 + i * es (Shifts). In the records it is named by its
 * multiplier, a repeat getting a copy number (Shifts.names). Pairs are in
 * the order of the tests' p-values: (a, b) for a < b, a the outer loop.
 */
final class Simulation {

  /** The decision of a test that was not computed. */
  static final int NOT_COMPUTED = -1;

  /** The simulation's number within its run and step. */
  final int index;

  /**
   * Each test's 0 or 1 from computeMetric, in the per-run file's order, or
   * NOT_COMPUTED for a test that was not run.
   */
  final int[] decisions;

  /** The topic of each score, in the order of the scores. */
  final int[] topics;

  /** Each system's shift multiplier, in the order of the score columns. */
  final int[] shifts;

  /** The scores, per system (in the order of shifts) then per topic. */
  final double[][] scores;

  /**
   * Raw p-values per base test (ttest, wilcoxon, anova, tukey), per pair;
   * a test that was not computed maps to null.
   */
  final Map<String, double[]> pvalues;

  Simulation(int index, int[] decisions, int[] topics, int[] shifts, double[][] scores,
             Map<String, double[]> pvalues) {
    this.index = index;
    this.decisions = decisions;
    this.topics = topics;
    this.shifts = shifts;
    this.scores = scores;
    this.pvalues = pvalues;
  }
}
