package io.github.alittlemorecraft.endurance;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.locale.Language;

public final class LanguageTest {
  private LanguageTest() {}

  public static void main(String[] args) throws IOException {
    var english = load("en_us");
    var russian = load("ru_ru");
    if (english.isEmpty() || !english.keySet().equals(russian.keySet())) {
      throw new AssertionError("Endurance translations have different or empty key sets");
    }
  }

  private static Map<String, String> load(String locale) throws IOException {
    var entries = new HashMap<String, String>();
    var path = "/assets/endurance/lang/" + locale + ".json";
    try (var input = Objects.requireNonNull(LanguageTest.class.getResourceAsStream(path), path)) {
      Language.loadFromJson(input, entries::put);
    }
    return entries;
  }
}
