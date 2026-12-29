package org.opentripplanner.street.search.direct;

import java.util.Optional;
import org.opentripplanner.service.vehiclerental.GeofencingZoneService;
import org.opentripplanner.street.api.path.StreetPath;
import org.opentripplanner.street.api.path.VertexArrival;
import org.opentripplanner.street.api.search.DirectStreetSearch;
import org.opentripplanner.street.api.search.DirectStreetSearchRequest;
import org.opentripplanner.street.search.via.ViaChain;
import org.opentripplanner.street.search.via.ViaPartSearch;
import org.opentripplanner.street.service.StreetLimitationParametersService;

/// The default [DirectStreetSearch].
///
/// With via locations, there is one search for each part between two consecutive locations, see
/// [ViaChain]. The parts are joined into a single path.
///
/// The search holds no state, so one instance can be shared by all requests.
public class DefaultDirectStreetSearch implements DirectStreetSearch {

  private final ViaPartSearch partSearch;

  /// @param preStartHook called before each search starts, like for checking that the request has
  ///                     not timed out
  public DefaultDirectStreetSearch(
    StreetLimitationParametersService streetLimitationParametersService,
    GeofencingZoneService geofencingZoneService,
    Runnable preStartHook
  ) {
    this.partSearch = new ViaPartSearch(
      streetLimitationParametersService,
      geofencingZoneService,
      preStartHook
    );
  }

  @Override
  public Optional<StreetPath> findPath(DirectStreetSearchRequest request) {
    var chain = partSearch.chain(
      request.request(),
      request.from(),
      request.vias(),
      request.to(),
      request.maxDuration()
    );
    if (chain.minimumTravelSeconds() >= request.maxDuration().toSeconds()) {
      return Optional.empty();
    }
    if (request.vias().isEmpty()) {
      return partSearch.search(
        request.request(),
        request.from(),
        request.to(),
        request.maxDuration()
      );
    }
    while (chain.hasNext()) {
      if (chain.searchNext().isEmpty()) {
        return Optional.empty();
      }
    }
    var arrivals = chain
      .parts()
      .stream()
      .map(StreetPath::toVertexArrival)
      .toArray(VertexArrival[]::new);
    return Optional.of(StreetPath.concat(arrivals));
  }
}
