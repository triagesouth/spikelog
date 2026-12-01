package io.github.triagesouth.spikelog;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** turns the samples of one slow tick into something a person can read */
public final class Report {
	public record Share(String name, int count, double percent) {}

	private static final int STACK_DEPTH = 14;
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	public static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	private final Samples.Tick tick;
	private final LocalDateTime when;
	private final boolean frozen;

	public Report(Samples.Tick tick, LocalDateTime when, boolean frozen) {
		this.tick = tick;
		this.when = when;
		this.frozen = frozen;
	}

	/** what the server was doing, biggest first */
	public List<Share> causes() {
		Map<String, Integer> counts = new HashMap<>();
		for (Samples.Sample s : tick.samples()) counts.merge(Classifier.classify(s.stack()), 1, Integer::sum);
		return sorted(counts, tick.samples().size());
	}

	/** methods that were on the stack in the most samples. a method counts once per sample even with recursion */
	public List<Share> hotMethods(int limit) {
		Map<String, Integer> counts = new HashMap<>();
		for (Samples.Sample s : tick.samples()) {
			Set<String> seen = new HashSet<>();
			for (StackTraceElement f : s.stack()) {
				String name = shortName(f);
				if (seen.add(name)) counts.merge(name, 1, Integer::sum);
			}
		}
		// the methods at the bottom are in every sample (the tick loop itself), they tell nothing
		int all = tick.samples().size();
		counts.values().removeIf(c -> c == all && all > 1);
		List<Share> list = sorted(counts, all);
		return list.subList(0, Math.min(limit, list.size()));
	}

	/** the stack that showed up most often, cut to the top frames */
	public List<String> commonStack() {
		Map<List<String>, Integer> counts = new LinkedHashMap<>();
		for (Samples.Sample s : tick.samples()) {
			List<String> top = Arrays.stream(s.stack()).limit(STACK_DEPTH).map(StackTraceElement::toString).toList();
			counts.merge(top, 1, Integer::sum);
		}
		return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(List.of());
	}

	/** short line for the console and chat */
	public String summary() {
		List<Share> c = causes();
		String took = frozen ? "has been running for " + ms(tick.millis()) : "took " + ms(tick.millis());
		if (c.isEmpty()) return "tick " + tick.number() + " " + took + ", no samples (it was slow before sampling started)";
		Share top = c.get(0);
		return String.format(Locale.ROOT, "tick %d %s, mostly %s (%.0f%%)", tick.number(), took, top.name(), top.percent());
	}

	public String fileName() {
		return FILE_TIME.format(when) + "_" + Math.round(tick.millis()) + "ms" + (frozen ? "_frozen" : "") + ".txt";
	}

	public String text(long limitMs) {
		StringBuilder sb = new StringBuilder();
		sb.append("spikelog report, ").append(TIME.format(when)).append('\n');
		sb.append(summary()).append('\n');
		sb.append("limit is ").append(limitMs).append(" ms, ").append(tick.samples().size()).append(" samples");
		if (!tick.samples().isEmpty()) {
			double first = (tick.samples().get(0).atNanos() - tick.startNanos()) / 1e6;
			sb.append(String.format(Locale.ROOT, " taken from %s into the tick on", ms(first)));
		}
		sb.append("\n");
		if (frozen) sb.append("the tick hadn't finished when this was written, the server might be stuck\n");

		sb.append("\nwhat the server was doing\n");
		for (Share s : causes()) sb.append(String.format(Locale.ROOT, "  %5.1f%%  %s%n", s.percent(), s.name()));

		sb.append("\nhot methods (how often each was on the stack)\n");
		for (Share s : hotMethods(15)) sb.append(String.format(Locale.ROOT, "  %5.1f%%  %s%n", s.percent(), s.name()));

		sb.append("\nmost common stack\n");
		for (String line : commonStack()) sb.append("  at ").append(line).append('\n');
		return sb.toString().replace("\r\n", "\n");
	}

	static String shortName(StackTraceElement f) {
		return f.getClassName() + "." + f.getMethodName();
	}

	static String ms(double ms) {
		return ms >= 10_000 ? String.format(Locale.ROOT, "%.1f s", ms / 1000) : Math.round(ms) + " ms";
	}

	private static List<Share> sorted(Map<String, Integer> counts, int total) {
		List<Share> out = new ArrayList<>();
		counts.forEach((k, v) -> out.add(new Share(k, v, total == 0 ? 0 : 100.0 * v / total)));
		out.sort(Comparator.comparingInt(Share::count).reversed().thenComparing(Share::name));
		return out;
	}
}
