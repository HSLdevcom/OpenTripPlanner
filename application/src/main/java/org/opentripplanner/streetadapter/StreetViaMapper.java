package org.opentripplanner.streetadapter;

import java.util.List;
import java.util.Objects;
import org.opentripplanner.routing.api.request.via.VisitViaLocation;
import org.opentripplanner.routing.linking.LinkingContext;
import org.opentripplanner.street.api.search.StreetVia;

/// Maps the via locations of a request to the via locations of a street search.
public final class StreetViaMapper {

  private StreetViaMapper() {}

  /// @param vias via locations with a coordinate, which is linked in the `linkingContext`
  public static List<StreetVia> map(List<VisitViaLocation> vias, LinkingContext linkingContext) {
    return vias
      .stream()
      .map(via ->
        new StreetVia(
          linkingContext.findVertices(Objects.requireNonNull(via.coordinateLocation())),
          via.minimumWaitTime()
        )
      )
      .toList();
  }
}
