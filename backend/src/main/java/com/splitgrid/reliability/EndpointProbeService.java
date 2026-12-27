package com.splitgrid.reliability;

import com.splitgrid.config.AppProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Separate low-timeout direct TCP reachability probes for yb1, yb2, yb3 bypassing load balancing.
 * Marks results strictly as endpoint reachability (not Raft membership/leader proof).
 */
@Service
@Profile("!migrate & !seed")
public class EndpointProbeService {

    private final List<HostPort> targets;
    private final int connectTimeoutMillis;
    private final Map<String, AtomicInteger> gauges = new ConcurrentHashMap<>();

    public EndpointProbeService(AppProperties props, MeterRegistry registry) {
        this.connectTimeoutMillis = Math.max(250, Math.min(3000, props.probes().connectTimeoutMillis()));
        this.targets = parseHosts(props.probes().hosts());
        for (HostPort hp : targets) {
            AtomicInteger gauge = new AtomicInteger(0);
            gauges.put(hp.name(), gauge);
            registry.gauge("splitgrid.yb.endpoint.reachable", Tags.of("node", hp.name()), gauge);
        }
    }

    public List<ReliabilityDtos.EndpointStatus> probeAll() {
        List<ReliabilityDtos.EndpointStatus> results = new ArrayList<>(targets.size());
        for (HostPort hp : targets) {
            boolean up = canConnect(hp.host(), hp.port());
            gauges.get(hp.name()).set(up ? 1 : 0);
            results.add(new ReliabilityDtos.EndpointStatus(hp.name(), up));
        }
        return results;
    }

    private boolean canConnect(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), connectTimeoutMillis);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private List<HostPort> parseHosts(String raw) {
        List<HostPort> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String entry : raw.split(",")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int colon = trimmed.lastIndexOf(':');
            if (colon > 0 && colon < trimmed.length() - 1) {
                String host = trimmed.substring(0, colon);
                int port = Integer.parseInt(trimmed.substring(colon + 1));
                out.add(new HostPort(host, host, port));
            } else {
                out.add(new HostPort(trimmed, trimmed, 5433));
            }
        }
        return out;
    }

    private record HostPort(String name, String host, int port) {}
}
