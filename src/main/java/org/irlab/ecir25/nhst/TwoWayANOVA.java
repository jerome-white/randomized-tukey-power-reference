package org.irlab.ecir25.nhst;

import org.apache.commons.math3.stat.StatUtils;
import org.jblas.DoubleMatrix;

// Implementation of ANOVA + TukeyHSD correction.
public final class TwoWayANOVA extends MulticomparisonsTest {

  @Override
  protected double[] computePValues(DoubleMatrix data, double[] observedDifferences) {
    int number_of_systems = data.columns;
    int number_of_topics = data.rows;

    int dfe = (number_of_topics - 1) * (number_of_systems - 1);

    double grand_mean = StatUtils.mean(data.data);

    // SS_total
    double ss_total = 0;
    for (double v : data.data) {
      ss_total += (v - grand_mean) * (v - grand_mean);
    }

    // SS_systems: T * sum_over_systems((mean_system - grand_mean)^2)
    double ss_systems = 0;
    for (int i = 0; i < number_of_systems; i++) {
      double mean_system = StatUtils.mean(data.getColumn(i).data);
      ss_systems += (mean_system - grand_mean) * (mean_system - grand_mean);
    }
    ss_systems *= number_of_topics;

    // SS_topics: S * sum_over_topics((mean_topic - grand_mean)^2)
    double ss_topics = 0;
    for (int t = 0; t < number_of_topics; t++) {
      double mean_topic = StatUtils.mean(data.getRow(t).data);
      ss_topics += (mean_topic - grand_mean) * (mean_topic - grand_mean);
    }
    ss_topics *= number_of_systems;

    double ss_error = ss_total - ss_systems - ss_topics;
    double ms_error = ss_error / dfe;

    for (int i = 0; i < data.columns; i++) {
      double[] column = data.getColumn(i).data;
      ss_error += StatUtils.variance(column) * (number_of_systems - 1);
    }

    double[] pvalues = new double[observedDifferences.length];

    for (int i = 0; i < observedDifferences.length; i++) {
      double observedDifference = observedDifferences[i];

      double stand_err = Math.sqrt(ms_error / number_of_topics);

      double tukeyhsd_statistic = Math.abs(observedDifference) / stand_err;

      double pvalue = Tukey.cumulative(tukeyhsd_statistic, 1, number_of_systems, dfe, false, false);
      pvalues[i] = pvalue;
    }

    return pvalues;
  }
}
