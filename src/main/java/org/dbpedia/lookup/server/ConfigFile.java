package org.dbpedia.lookup.server;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.FieldDefinition;
import org.dbpedia.lookup.config.Json;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.config.LookupField;
import org.dbpedia.lookup.config.SearchDefaults;
import org.dbpedia.lookup.config.SearchSettings;
import org.dbpedia.lookup.config.Validation;
import org.dbpedia.lookup.config.ValidationResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A configuration file: {@code config.yml} in the data directory, or the deprecated {@code -c}
 * file. In the current format it has the top-level keys {@code dataSources}, {@code search} and
 * {@code fields}. A file with any other top-level key (e.g. {@code lookupFields} or
 * {@code indexPath}) is a Lookup 1.x config and is translated.
 */
public final class ConfigFile {

    private static final Logger logger = LoggerFactory.getLogger(ConfigFile.class);

    private static final String HEADER = String.join("\n",
            "# DBpedia Lookup configuration.",
            "# Lookup reads this file at startup and rewrites it on every change over the API",
            "# (/api/config). Edit it only while Lookup is stopped; comments are not kept.",
            "");

    private static final Set<String> KEYS = Set.of("dataSources", "search", "fields");

    private final LookupConfiguration configuration;

    private final boolean legacy;

    private final StartupOptions legacyOptions = new StartupOptions();

    private ConfigFile(LookupConfiguration configuration, boolean legacy) {
        this.configuration = configuration;
        this.legacy = legacy;
    }

    /**
     * Reads and validates the file. Throws {@link ConfigurationException} with all validation
     * errors if it is invalid, and IOException if it cannot be read or parsed.
     */
    public static ConfigFile read(String path) throws IOException {
        JsonNode tree;
        try (InputStream in = new FileInputStream(path)) {
            tree = Json.readTree(in);
        }

        ConfigFile file;
        if (tree == null || tree.isMissingNode() || tree.isNull()) {
            file = new ConfigFile(LookupConfiguration.empty(), false);
        } else if (!tree.isObject()) {
            throw new IOException(path + ": expected a YAML map with dataSources, search and fields");
        } else if (tree.has("dataSource")) {
            throw new IOException(path + ": dataSource is now dataSources, a map from a name of your choice to each "
                    + "data source; see doc/server.md");
        } else if (isCurrentFormat(tree)) {
            file = new ConfigFile(Json.convert(tree, LookupConfiguration.class), false);
        } else {
            file = translate(path, tree);
        }

        ValidationResult result = Validation.validateConfiguration(file.configuration);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        return file;
    }

    private static boolean isCurrentFormat(JsonNode tree) {
        Iterator<String> names = tree.fieldNames();
        while (names.hasNext()) {
            if (!KEYS.contains(names.next())) {
                return false;
            }
        }
        return true;
    }

    /** The top-level keys of a Lookup 1.x server config; any other key is an error, as in 1.x. */
    @SuppressWarnings("unused")
    private static final class LegacyConfig {
        public String version;
        public String indexPath;
        public LookupField[] lookupFields;
        public float exactMatchBoost;
        public float prefixMatchBoost;
        public float fuzzyMatchBoost;
        public int fuzzyEditDistance;
        public int fuzzyPrefixLength;
        public int maxResults;
        public int maxResultsCap;
        public float minScore;
        public String format;
        public String boostFormula;
        public String formatTemplate;
        public int logInterval;
        public int maxBufferedDocs;
    }

    /** Translates a 1.x config so that it behaves exactly as it did in 1.x. */
    private static ConfigFile translate(String path, JsonNode tree) throws IOException {
        LegacyConfig old;
        try {
            old = Json.convert(tree, LegacyConfig.class);
        } catch (Exception e) {
            throw new IOException(path + ": neither the current format (dataSources, search, fields) nor a valid 1.x config: "
                    + e.getMessage(), e);
        }

        Map<String, FieldDefinition> fields = new LinkedHashMap<>();
        if (old.lookupFields != null) {
            for (LookupField field : old.lookupFields) {
                fields.put(field.getName(), translate(field));
            }
        }

        // 1.x copied every value from the file, so an omitted number was 0 and an omitted format XML
        SearchSettings search = new SearchSettings(old.exactMatchBoost, old.prefixMatchBoost, old.fuzzyMatchBoost,
                old.fuzzyEditDistance, old.fuzzyPrefixLength, old.maxResults, old.maxResultsCap, old.minScore,
                old.format == null || old.format.isEmpty() ? SearchSettings.FORMAT_XML : old.format, old.boostFormula);

        ConfigFile file = new ConfigFile(new LookupConfiguration(null, search, fields), true);
        if (old.indexPath != null) {
            file.legacyOptions.setIndexPath(old.indexPath);
        }
        if (old.maxBufferedDocs > 0) {
            file.legacyOptions.setMaxBufferedDocs(old.maxBufferedDocs);
        }
        if (old.logInterval > 0) {
            file.legacyOptions.setLogInterval(old.logInterval);
        }
        if (old.formatTemplate != null) {
            file.legacyOptions.setFormatTemplate(old.formatTemplate);
        }
        File parent = new File(path).getAbsoluteFile().getParentFile();
        if (parent != null) {
            file.legacyOptions.setHome(parent.getPath());
        }
        return file;
    }

    private static FieldDefinition translate(LookupField old) {
        SearchDefaults search = new SearchDefaults(old.getWeight(), old.isQueryByDefault(), old.isRequired(),
                old.isExact(), old.tokenize(), old.isAllowPartialMatch(), old.isHighlight(),
                old.getAliases() == null ? null : List.of(old.getAliases()));
        return new FieldDefinition(old.getName(), old.getType(), search, null);
    }

    /**
     * Writes the configuration to {@code path}: into a temporary file next to it, then moved over
     * it in one step, so a crash never leaves half a file. Where the target cannot be replaced
     * (e.g. a single file bind-mounted into a container) it is overwritten in place.
     */
    public static void write(Path path, LookupConfiguration configuration) throws IOException {
        byte[] content = (HEADER + Json.writeYaml(configuration)).getBytes(StandardCharsets.UTF_8);
        Path target = path.toAbsolutePath();
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
        try {
            Files.write(temp, content);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                if (Files.isDirectory(target)) {
                    throw e;
                }
                logger.warn("Cannot replace " + target + " in one step (" + e + "), overwriting it in place");
                Files.write(target, content);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public LookupConfiguration getConfiguration() {
        return configuration;
    }

    public boolean isLegacy() {
        return legacy;
    }

    /**
     * Fills startup options that were not given on the command line with the values of a 1.x
     * config (index path, buffered documents, log interval, format template, home).
     */
    public void applyLegacyOptions(StartupOptions options) {
        if (!legacy) {
            return;
        }
        if (!options.hasIndexPath() && legacyOptions.hasIndexPath()) {
            options.setIndexPath(legacyOptions.getIndexPath());
        }
        if (!options.hasMaxBufferedDocs() && legacyOptions.hasMaxBufferedDocs()) {
            options.setMaxBufferedDocs(legacyOptions.getMaxBufferedDocs());
        }
        if (!options.hasLogInterval() && legacyOptions.hasLogInterval()) {
            options.setLogInterval(legacyOptions.getLogInterval());
        }
        if (options.getFormatTemplate() == null) {
            options.setFormatTemplate(legacyOptions.getFormatTemplate());
        }
        if (options.getHome() == null) {
            options.setHome(legacyOptions.getHome());
        }
    }
}
