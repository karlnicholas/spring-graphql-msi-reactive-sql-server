package com.example.spring_graphql_msi_reactive_sql_server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Timer;
import org.mssqllib.r2dbc.mssql.PerformanceActivity;
import org.mssqllib.r2dbc.mssql.PerformanceLogCallback;
import org.mssqllib.r2dbc.mssql.PerformanceLogEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Bridges mssqllib's zero-dependency {@link PerformanceLogCallback} SPI to Spring Boot's
 * Micrometer {@link MeterRegistry} (automatically exported to Azure Monitor / Application
 * Insights when the Java agent is attached) and retains an in-memory summary for
 * {@code /diagnostics/performance}.
 */
@Component
public class R2dbcPerformanceMonitor implements PerformanceLogCallback {

	private static final Logger log = LoggerFactory.getLogger(R2dbcPerformanceMonitor.class);
	private static final int MAX_RECENT = 20;

	private final ObjectProvider<MeterRegistry> meterRegistryProvider;
	private final Map<PerformanceActivity, ActivityStats> stats =
		new EnumMap<>(PerformanceActivity.class);
	private final Deque<Map<String, Object>> recent = new ArrayDeque<>(MAX_RECENT);

	public R2dbcPerformanceMonitor(ObjectProvider<MeterRegistry> meterRegistryProvider) {
		this.meterRegistryProvider = meterRegistryProvider;
	}

	@Override
	public void publish(PerformanceLogEntry entry) {
		recordMicrometer(entry);
		recordInMemory(entry);
		if (log.isDebugEnabled()) {
			log.debug(
				"r2dbc.mssql activity={} spid={} durationMs={} type={} outcome={} serverError={}",
				entry.getActivity(),
				entry.getSpid(),
				roundMs(entry.getDurationNanos()),
				entry.getStatementType(),
				outcome(entry),
				entry.getServerErrorNumber());
		}
	}

	public synchronized Map<String, Object> snapshot() {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("enabled", true);
		body.put("meterRegistries", Metrics.globalRegistry.getRegistries().stream()
			.map(r -> r.getClass().getSimpleName())
			.toList());
		Map<String, Object> activities = new LinkedHashMap<>();
		for (Map.Entry<PerformanceActivity, ActivityStats> item : stats.entrySet()) {
			activities.put(item.getKey().name(), item.getValue().toMap());
		}
		body.put("activities", activities);
		body.put("recent", new ArrayList<>(recent));
		return body;
	}

	private void recordMicrometer(PerformanceLogEntry entry) {
		MeterRegistry registry = resolveMeterRegistry();
		if (registry == null) {
			return;
		}
		String metricName =
			"r2dbc.mssql." + entry.getActivity().name().toLowerCase(Locale.ROOT).replace('_', '.');
		String database = entry.getDatabase() != null ? entry.getDatabase() : "unknown";
		String statementType =
			entry.getStatementType() != null ? entry.getStatementType().name() : "none";
		Timer.builder(metricName)
			.description("mssqllib R2DBC driver " + entry.getActivity().name() + " duration")
			.tag("database", database)
			.tag("statementType", statementType)
			.tag("outcome", outcome(entry))
			.tag("serverError", String.valueOf(entry.getServerErrorNumber()))
			.register(registry)
			.record(entry.getDurationNanos(), TimeUnit.NANOSECONDS);
	}

	private MeterRegistry resolveMeterRegistry() {
		MeterRegistry springRegistry = meterRegistryProvider.getIfAvailable();
		if (!Metrics.globalRegistry.getRegistries().isEmpty()) {
			if (springRegistry != null
					&& springRegistry != Metrics.globalRegistry
					&& !Metrics.globalRegistry.getRegistries().contains(springRegistry)) {
				Metrics.globalRegistry.add(springRegistry);
			}
			return Metrics.globalRegistry;
		}
		return springRegistry;
	}

	private synchronized void recordInMemory(PerformanceLogEntry entry) {
		stats.computeIfAbsent(entry.getActivity(), ignored -> new ActivityStats()).record(entry);
		if (recent.size() >= MAX_RECENT) {
			recent.removeLast();
		}
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("activity", entry.getActivity().name());
		item.put("spid", entry.getSpid());
		item.put("durationMs", roundMs(entry.getDurationNanos()));
		item.put("host", entry.getHost());
		item.put("database", entry.getDatabase());
		if (entry.getStatementType() != null) {
			item.put("statementType", entry.getStatementType().name());
		}
		item.put("outcome", outcome(entry));
		if (entry.getServerErrorNumber() != 0) {
			item.put("serverErrorNumber", entry.getServerErrorNumber());
		}
		if (entry.getError() != null) {
			item.put("errorType", entry.getError().getClass().getSimpleName());
		}
		recent.addFirst(item);
	}

	private static String outcome(PerformanceLogEntry entry) {
		if (entry.isCancelled()) {
			return "cancelled";
		}
		if (entry.getError() != null || entry.getServerErrorNumber() != 0) {
			return "error";
		}
		return "ok";
	}

	private static double roundMs(long nanos) {
		return Math.round(nanos / 1_000.0) / 1_000.0;
	}

	private static final class ActivityStats {

		private long count;
		private long errors;
		private long cancelled;
		private long totalNanos;
		private long maxNanos;
		private long lastNanos;
		private int lastSpid;

		private void record(PerformanceLogEntry entry) {
			long nanos = entry.getDurationNanos();
			count++;
			if (entry.isCancelled()) {
				cancelled++;
			}
			else if (entry.getError() != null || entry.getServerErrorNumber() != 0) {
				errors++;
			}
			totalNanos += nanos;
			if (nanos > maxNanos) {
				maxNanos = nanos;
			}
			lastNanos = nanos;
			lastSpid = entry.getSpid();
		}

		private Map<String, Object> toMap() {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("count", count);
			map.put("errors", errors);
			map.put("cancelled", cancelled);
			map.put("lastDurationMs", roundMs(lastNanos));
			map.put("avgDurationMs", count > 0 ? roundMs(totalNanos / count) : 0.0);
			map.put("maxDurationMs", roundMs(maxNanos));
			map.put("lastSpid", lastSpid);
			return map;
		}

	}

}
