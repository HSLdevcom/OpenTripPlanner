package org.opentripplanner.street.api.search;

import java.util.List;

/// A street search for the stops of a transit search which are reached through via locations. An
/// access visits the via locations at the start of the trip, from the origin, before walking or
/// riding on to a stop. An egress leaves a stop and visits the via locations at the end of the trip,
/// before reaching the destination.
///
/// The way between the via locations follows the same rules as a [DirectStreetSearch]: a vehicle
/// which can't be kept while visiting a via location is only used between the origin and the first
/// via location of an access, or between the last via location and the destination of an egress.
///
/// The stops which are reached without visiting any via location are not part of this search.
public interface ViaAccessEgressSearch {
  /// Find the stops reached from each via location which can be reached within the limits of the
  /// request. A stop may be found several times, once for each number of via locations visited.
  List<ViaStopArrival> findStops(ViaAccessEgressSearchRequest request);
}
