package io.github.triagesouth.spikelog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** writes reports into a folder and deletes the oldest ones so it doesn't grow forever */
public final class ReportFiles {
	private final Path dir;

	public ReportFiles(Path dir) {
		this.dir = dir;
	}

	public Path write(String name, String text, int keep) throws IOException {
		Files.createDirectories(dir);
		Path file = dir.resolve(name);
		Files.writeString(file, text);
		cleanup(keep);
		return file;
	}

	public List<Path> list() throws IOException {
		if (!Files.isDirectory(dir)) return List.of();
		try (Stream<Path> s = Files.list(dir)) {
			// names start with the date, so sorting by name is sorting by time
			return s.filter(p -> p.getFileName().toString().endsWith(".txt")).sorted().toList();
		}
	}

	void cleanup(int keep) throws IOException {
		List<Path> all = list();
		for (int i = 0; i < all.size() - keep; i++) Files.deleteIfExists(all.get(i));
	}
}
