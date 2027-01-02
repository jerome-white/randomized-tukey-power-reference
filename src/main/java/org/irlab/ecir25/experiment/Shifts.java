package org.irlab.ecir25.experiment;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The systems' shift multipliers, and their names in the records (#7).
 *
 * A system with multiplier i has the run's curves with weights scaled by
 * 1 + i * es. By default the multipliers are the authors' consecutive
 * integers around 0 (SystemModel.java at e6bcc5c). The property shifts
 * sets them: lists of multipliers separated by semicolons, each list for
 * the number of systems that is its length, for example
 * -Dshifts=0,0,1;-2,-1,0,0,1 for 3 and 5 systems. Equal multipliers give
 * equal systems, since they draw from the same curves.
 */
final class Shifts {

  private Shifts() {
  }

  /** The authors' multipliers for m systems, in their order. */
  static int[] authors(int systems) {
    int posFitted = (systems / 2) + 1;
    int limit = systems - posFitted;
    int upperLimit;
    if (systems % 2 == 0) {
      upperLimit = limit + 1;
    } else {
      upperLimit = limit;
    }

    int[] shifts = new int[limit + upperLimit + 1];
    for (int i = -limit; i <= upperLimit; i++) {
      shifts[i + limit] = i;
    }
    return shifts;
  }

  /**
   * The lists of the property shifts, keyed by their length: empty
   * without the property. Two lists of the same length are an error.
   */
  static Map<Integer, int[]> given() {
    Map<Integer, int[]> lists = new HashMap<>();
    String property = System.getProperty("shifts");
    if (property == null) {
      return lists;
    }

    for (String list : property.split(";")) {
      int[] shifts = Arrays.stream(list.split(","))
                           .map(String::trim)
                           .mapToInt(Integer::parseInt)
                           .toArray();
      if (lists.put(shifts.length, shifts) != null) {
        throw new IllegalArgumentException("shifts has two lists for " + shifts.length + " systems: " + property);
      }
    }
    return lists;
  }

  /**
   * Checks the property shifts against the grid's numbers of systems: a
   * list for a number the grid does not run is an error.
   */
  static void check(int[] numbersOfSystems) {
    for (int length : given().keySet()) {
      if (Arrays.stream(numbersOfSystems).noneMatch(x -> x == length)) {
        throw new IllegalArgumentException(
            "shifts has a list for " + length + " systems, which the grid does not run: "
            + System.getProperty("shifts"));
      }
    }
  }

  /** The multipliers for m systems: the list of length m, the authors' without one. */
  static int[] forSystems(int systems) {
    int[] shifts = given().get(systems);
    return shifts == null ? authors(systems) : shifts;
  }

  /**
   * Each system's name in the records: its multiplier, as the authors'
   * systems have always been named; a multiplier that repeats gets a copy
   * number from its second occurrence on, in order: 0, 0#2, 0#3. Without
   * repeats the names are the multipliers, as before.
   */
  static String[] names(int[] shifts) {
    Map<Integer, Integer> seen = new HashMap<>();
    String[] names = new String[shifts.length];
    for (int s = 0; s < shifts.length; s++) {
      int copy = seen.merge(shifts[s], 1, Integer::sum);
      names[s] = copy == 1 ? Integer.toString(shifts[s]) : shifts[s] + "#" + copy;
    }
    return names;
  }
}
