package org.opentripplanner.routing.algorithm.raptoradapter.router.street;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.opentripplanner.framework.application.OTPRequestTimeoutException;
import org.opentripplanner.place.api.ViaNearbyStop;
import org.opentripplanner.routing.api.request.RouteRequest;
import org.opentripplanner.routing.api.request.via.ViaLocation;
import org.opentripplanner.routing.api.request.via.VisitViaLocation;
import org.opentripplanner.routing.linking.LinkingContext;
import org.opentripplanner.street.api.search.ViaAccessEgressSearch;
import org.opentripplanner.street.api.search.ViaAccessEgressSearchRequest;
import org.opentripplanner.street.geometry.WgsCoordinate;
import org.opentripplanner.street.model.StreetMode;
import org.opentripplanner.street.model.edge.ExtensionRequestContext;
import org.opentripplanner.streetadapter.StreetSearchRequestMapper;
import org.opentripplanner.streetadapter.StreetViaMapper;

/**
 * Finds the access/egress stops which are reached through the via locations of a request, see
 * {@link ViaAccessEgressSearch}. The stops reached without visiting any via location are found by
 * {@link AccessEgressRouter}.
 */
public class ViaAccessEgressRouter {

  private ViaAccessEgressRouter() {}

  /**
   * @return the stops reached through one or more via locations, or empty if the access/egress
   *         can't visit any via location
   */
  public static List<ViaNearbyStop> findAccessEgresses(
    ViaAccessEgressSearch search,
    RouteRequest request,
    StreetMode streetMode,
    Collection<ExtensionRequestContext> extensionRequestContexts,
    AccessEgressType accessOrEgress,
    Duration durationLimit,
    int maxStopCount,
    LinkingContext linkingContext
  ) {
    var vias = visitableVias(request.listViaLocations(), accessOrEgress);
    if (vias.isEmpty() || streetMode == StreetMode.NOT_SET) {
      return List.of();
    }
    var origin = linkingContext.findVertices(
      accessOrEgress.isAccess() ? request.from() : request.to()
    );
    if (origin.isEmpty()) {
      return List.of();
    }
    OTPRequestTimeoutException.checkForTimeout();

    var streetRequest = StreetSearchRequestMapper.map(request)
      .withMode(streetMode)
      .withExtensionRequestContexts(extensionRequestContexts)
      .withArriveBy(accessOrEgress.isEgress())
      .build();
    var searchRequest = ViaAccessEgressSearchRequest.of()
      .withRequest(streetRequest)
      .withVias(StreetViaMapper.map(vias, linkingContext))
      .withMaxDuration(durationLimit)
      .withMaxStopCount(maxStopCount);
    if (accessOrEgress.isAccess()) {
      searchRequest.withFrom(origin);
    } else {
      searchRequest.withTo(origin);
    }
    return search.findStops(searchRequest.build()).stream().map(ViaNearbyStop::of).toList();
  }

  /**
   * The coordinate of the via location which an access visits first, next to the origin, or which
   * an egress visits last, next to the destination. A vehicle which can't be kept while visiting a
   * via location, like a taxi, is only used between it and the origin or the destination.
   *
   * @return empty if the access or egress can't visit any via location
   */
  public static Optional<WgsCoordinate> viaNextToOriginOrDestination(
    RouteRequest request,
    AccessEgressType type
  ) {
    var vias = visitableVias(request.listViaLocations(), type);
    if (vias.isEmpty()) {
      return Optional.empty();
    }
    return (type.isAccess() ? vias.getFirst() : vias.getLast()).coordinate();
  }

  /**
   * The via locations which an access or egress can visit on the street network: the visit via
   * locations with a coordinate at the start of the trip for an access, or at the end of the trip
   * for an egress, in the order they are visited. They end at the first via location which can only
   * be visited by transit, like a stop or a pass-through location.
   */
  static List<VisitViaLocation> visitableVias(List<ViaLocation> vias, AccessEgressType type) {
    var ordered = type.isAccess() ? vias : vias.reversed();
    var result = new ArrayList<VisitViaLocation>();
    for (var via : ordered) {
      if (!(via instanceof VisitViaLocation visit) || visit.coordinate().isEmpty()) {
        break;
      }
      result.add(visit);
    }
    return type.isAccess() ? result : result.reversed();
  }
}
