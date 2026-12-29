package org.opentripplanner.street.search.via;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.opentripplanner.astar.strategy.DurationSkipEdgeStrategy;
import org.opentripplanner.service.vehiclerental.GeofencingZoneService;
import org.opentripplanner.street.api.path.StreetPath;
import org.opentripplanner.street.api.request.StreetSearchRequest;
import org.opentripplanner.street.api.search.StreetVia;
import org.opentripplanner.street.model.StreetMode;
import org.opentripplanner.street.model.vertex.Vertex;
import org.opentripplanner.street.search.ArriveByDestinationZones;
import org.opentripplanner.street.search.EuclideanRemainingWeightHeuristic;
import org.opentripplanner.street.search.StreetSearchBuilder;
import org.opentripplanner.street.search.strategy.DominanceFunctions;
import org.opentripplanner.street.service.StreetLimitationParametersService;

/// Searches the parts of a way through via locations, see [ViaChain], and holds the rules which
/// apply to all of them.
///
/// The search holds no state, so one instance can be shared by all requests.
public final class ViaPartSearch {

  private final StreetLimitationParametersService streetLimitationParametersService;
  private final GeofencingZoneService geofencingZoneService;
  private final Runnable preStartHook;

  /// @param preStartHook called before each search starts, like for checking that the request has
  ///                     not timed out
  public ViaPartSearch(
    StreetLimitationParametersService streetLimitationParametersService,
    GeofencingZoneService geofencingZoneService,
    Runnable preStartHook
  ) {
    this.streetLimitationParametersService = Objects.requireNonNull(
      streetLimitationParametersService
    );
    this.geofencingZoneService = Objects.requireNonNull(geofencingZoneService);
    this.preStartHook = Objects.requireNonNull(preStartHook);
  }

  /// The chain of parts from `from` through the `vias` to `to`, see [ViaChain]. It needs an origin,
  /// a destination or both.
  ///
  /// @param from the origin, or null if the way starts at the first via location
  /// @param to   the destination, or null if the way ends at the last via location
  public ViaChain chain(
    StreetSearchRequest request,
    @Nullable Set<Vertex> from,
    List<StreetVia> vias,
    @Nullable Set<Vertex> to,
    Duration maxDuration
  ) {
    return new ViaChain(this, request, from, vias, to, maxDuration);
  }

  /// The mode used after the first via location. A vehicle which is rented, parked or driven by
  /// someone else is only used between the origin and the first via location, since it can't be
  /// kept while visiting a via location. The rest of the way is walked.
  ///
  /// TODO We might want to continue with the vehicle if there is no wait time at a via location.
  public static StreetMode modeAfterFirstVia(StreetMode mode) {
    if (mode.includesParking() || mode.includesRenting() || mode.includesPickup()) {
      return StreetMode.WALK;
    }
    return mode;
  }

  /// The maximum speed of the mode in meters per second, assuming that it can't travel faster than
  /// the speed in the request, or the maximum car speed for modes which include driving.
  double maxSpeed(StreetSearchRequest request, StreetMode mode) {
    if (mode.includesDriving()) {
      return streetLimitationParametersService.maxCarSpeed();
    }
    if (mode.includesBiking()) {
      return request.bike().speed();
    }
    if (mode.includesScooter()) {
      return request.scooter().speed();
    }
    if (mode.includesWalking()) {
      // For wheelchair searches, the walk speed is the wheelchair speed
      return request.walk().speed();
    }
    throw new IllegalStateException("Could not set max speed for StreetMode " + mode);
  }

  /// The area close to any of the vertices, see [StreetSearchRequest#closenessEnvelope(Coordinate)].
  static Envelope closenessEnvelope(Set<Vertex> vertices) {
    var envelope = new Envelope();
    for (var vertex : vertices) {
      envelope.expandToInclude(StreetSearchRequest.closenessEnvelope(vertex.getCoordinate()));
    }
    return envelope;
  }

  /// A single A* search, which stops at the first path reaching the destination.
  public Optional<StreetPath> search(
    StreetSearchRequest request,
    Set<Vertex> from,
    Set<Vertex> to,
    Duration maxDuration
  ) {
    var searchRequest = StreetSearchRequest.copyOf(request)
      .withArriveByDestinationZones(
        ArriveByDestinationZones.find(geofencingZoneService, request.arriveBy(), request.mode(), to)
      )
      .build();
    return StreetSearchBuilder.of()
      .withPreStartHook(preStartHook)
      .withHeuristic(new EuclideanRemainingWeightHeuristic(streetLimitationParametersService))
      .withSkipEdgeStrategy(new DurationSkipEdgeStrategy<>(maxDuration))
      // FORCING the dominance function to weight only
      .withDominanceFunction(new DominanceFunctions.MinimumWeight())
      .withRequest(searchRequest)
      .withFrom(from)
      .withTo(to)
      .getPathsToTarget()
      .stream()
      .findFirst();
  }
}
