package org.opentripplanner.street.search.via;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.opentripplanner.astar.spi.TraverseVisitor;
import org.opentripplanner.astar.strategy.DurationSkipEdgeStrategy;
import org.opentripplanner.astar.strategy.MaxCountTerminationStrategy;
import org.opentripplanner.core.model.id.FeedScopedId;
import org.opentripplanner.service.vehiclerental.GeofencingZoneService;
import org.opentripplanner.street.api.path.StreetPath;
import org.opentripplanner.street.api.path.VertexArrival;
import org.opentripplanner.street.api.request.StreetSearchRequest;
import org.opentripplanner.street.api.search.StreetVia;
import org.opentripplanner.street.api.search.ViaAccessEgressSearch;
import org.opentripplanner.street.api.search.ViaAccessEgressSearchRequest;
import org.opentripplanner.street.api.search.ViaStopArrival;
import org.opentripplanner.street.model.edge.Edge;
import org.opentripplanner.street.model.vertex.TransitStopVertex;
import org.opentripplanner.street.path.DefaultVertexArrival;
import org.opentripplanner.street.search.StreetSearchBuilder;
import org.opentripplanner.street.search.state.State;
import org.opentripplanner.street.search.strategy.DominanceFunctions;
import org.opentripplanner.street.service.StreetLimitationParametersService;

/// The default [ViaAccessEgressSearch].
///
/// The via locations are visited by a [ViaChain], which is searched forward in time from the origin
/// of an access, or backward in time from the destination of an egress. From each via location
/// reached, there is a search for the stops, which starts after the minimum wait time at the via
/// location and may only use the duration and the timeout left by the chain.
///
/// The search holds no state, so one instance can be shared by all requests.
public class DefaultViaAccessEgressSearch implements ViaAccessEgressSearch {

  private final ViaPartSearch partSearch;
  private final Runnable preStartHook;

  /// @param preStartHook called before each search starts, like for checking that the request has
  ///                     not timed out
  public DefaultViaAccessEgressSearch(
    StreetLimitationParametersService streetLimitationParametersService,
    GeofencingZoneService geofencingZoneService,
    Runnable preStartHook
  ) {
    this.partSearch = new ViaPartSearch(
      streetLimitationParametersService,
      geofencingZoneService,
      preStartHook
    );
    this.preStartHook = Objects.requireNonNull(preStartHook);
  }

  @Override
  public List<ViaStopArrival> findStops(ViaAccessEgressSearchRequest request) {
    boolean egress = request.request().arriveBy();
    var vias = request.vias();
    var chain = partSearch.chain(
      request.request(),
      request.from(),
      vias,
      request.to(),
      request.maxDuration()
    );
    var results = new ArrayList<ViaStopArrival>();
    for (int visited = 1; chain.hasNext(); visited++) {
      if (chain.searchNext().isEmpty()) {
        break;
      }
      var via = egress ? vias.get(vias.size() - visited) : vias.get(visited - 1);
      var parts = chain.parts().stream().map(StreetPath::toVertexArrival).toList();
      for (var stop : findStopsFromVia(request, via, chain).entrySet()) {
        var arrival = DefaultVertexArrival.of(stop.getValue());
        results.add(new ViaStopArrival(stop.getKey(), concat(egress, parts, arrival), visited));
      }
    }
    return results;
  }

  /// The first state reaching each stop from the via location, which can be boarded or alighted.
  private Map<FeedScopedId, State> findStopsFromVia(
    ViaAccessEgressSearchRequest request,
    StreetVia via,
    ViaChain chain
  ) {
    var durationLeft = chain.durationLeft();
    var timeoutLeft = chain.timeoutLeft();
    if (!durationLeft.isPositive() || !timeoutLeft.isPositive()) {
      return Map.of();
    }
    var original = request.request();
    boolean egress = original.arriveBy();
    var viaEnvelope = ViaPartSearch.closenessEnvelope(via.vertices());
    var stopRequest = StreetSearchRequest.copyOf(original)
      .withStartTime(chain.time())
      .withTimeout(timeoutLeft)
      .withMode(ViaPartSearch.modeAfterFirstVia(original.mode()))
      .withFromEnvelope(egress ? null : viaEnvelope)
      .withToEnvelope(egress ? viaEnvelope : null)
      .build();

    var visitor = new StopVisitor();
    var search = StreetSearchBuilder.of()
      .withPreStartHook(preStartHook)
      .withSkipEdgeStrategy(new DurationSkipEdgeStrategy<>(durationLeft))
      .withDominanceFunction(new DominanceFunctions.MinimumWeight())
      .withTraverseVisitor(visitor)
      .withRequest(stopRequest)
      .withFrom(egress ? null : via.vertices())
      .withTo(egress ? via.vertices() : null);
    if (request.maxStopCount() > 0) {
      search.withTerminationStrategy(
        new MaxCountTerminationStrategy<>(request.maxStopCount(), StopVisitor::isAtStop)
      );
    }
    search.getShortestPathTree();
    return visitor.stops;
  }

  /// The whole way in chronological order, from the origin through the via locations to the stop of
  /// an access, or from the stop through the via locations to the destination of an egress.
  private static VertexArrival concat(
    boolean egress,
    List<VertexArrival> parts,
    VertexArrival stopArrival
  ) {
    var arrivals = new ArrayList<VertexArrival>(parts.size() + 1);
    if (egress) {
      arrivals.add(stopArrival);
      arrivals.addAll(parts);
    } else {
      arrivals.addAll(parts);
      arrivals.add(stopArrival);
    }
    return StreetPath.concat(arrivals.toArray(VertexArrival[]::new)).toVertexArrival();
  }

  /// Collects the first state reaching each stop. The search visits the states in the order of
  /// their weight, so it is the best one.
  private static class StopVisitor implements TraverseVisitor<State, Edge> {

    private final Map<FeedScopedId, State> stops = new LinkedHashMap<>();

    /// A state at a stop, which can board or alight there. A state which can't, like one still
    /// renting a vehicle, must not count as reaching the stop.
    static boolean isAtStop(State state) {
      return state.getVertex() instanceof TransitStopVertex && state.isFinal();
    }

    @Override
    public void visitVertex(State state) {
      if (isAtStop(state)) {
        stops.putIfAbsent(((TransitStopVertex) state.getVertex()).getId(), state);
      }
    }

    @Override
    public void visitEdge(Edge edge) {}

    @Override
    public void visitEnqueue() {}
  }
}
