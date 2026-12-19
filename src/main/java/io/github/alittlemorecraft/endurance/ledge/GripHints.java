package io.github.alittlemorecraft.endurance.ledge;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

final class GripHints {
  private static final int LIMIT = 5;
  private final Path directory;
  private UUID player;
  private int shown;

  GripHints(Path directory) {
    this.directory = directory;
  }

  boolean show(UUID id) {
    Path file = directory.resolve(id + ".txt");
    if (!id.equals(player)) {
      player = id;
      shown = 0;
      try {
        if (Files.isRegularFile(file))
          shown = Math.clamp(Integer.parseInt(Files.readString(file).trim()), 0, LIMIT);
      } catch (IOException | NumberFormatException failure) {
        LogUtils.getLogger().warn("Could not read the ledge tutorial count", failure);
      }
    }
    if (shown >= LIMIT) return false;
    shown++;
    try {
      Files.createDirectories(directory);
      Files.writeString(file, Integer.toString(shown));
    } catch (IOException failure) {
      LogUtils.getLogger().warn("Could not save the ledge tutorial count", failure);
    }
    return true;
  }
}
