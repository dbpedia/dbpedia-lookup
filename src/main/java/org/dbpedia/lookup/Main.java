package org.dbpedia.lookup;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.HelpFormatter;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;
import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.server.LookupServer;
import org.dbpedia.lookup.server.StartupOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Starts Lookup: an HTTP server with the search, configuration and index API. All options are
 * optional; without any, Lookup uses ./data for config.yml and the index.
 */
public class Main {

    private static final Logger logger = LoggerFactory.getLogger(Main.class);

    /**
     * The version from the jar manifest (the pom.xml version), or "dev" when not running from the
     * built jar, for example from an IDE.
     */
    public static String getVersion() {
        String version = Main.class.getPackage().getImplementationVersion();
        return version != null ? version : "dev";
    }

    static Options options() {
        Options options = new Options();
        options.addOption(Option.builder("p").longOpt("port").hasArg().argName("port")
                .desc("HTTP port (default " + StartupOptions.DEFAULT_PORT + ")").build());
        options.addOption(Option.builder().longOpt("data").hasArg().argName("dir")
                .desc("Data directory with config.yml and the index (default " + StartupOptions.DEFAULT_DATA + ")").build());
        options.addOption(Option.builder().longOpt("max-buffered-docs").hasArg().argName("n")
                .desc("Flush the index writer after n buffered documents (default: Lucene's)").build());
        options.addOption(Option.builder().longOpt("log-interval").hasArg().argName("n")
                .desc("Log every n-th binding during index runs (default: none)").build());
        options.addOption(Option.builder().longOpt("format-template").hasArg().argName("file")
                .desc("XSLT template applied to XML search results").build());
        options.addOption(Option.builder("c").longOpt("config").hasArg().argName("file")
                .desc("DEPRECATED: copied to config.yml in the data directory if there is none yet; "
                        + "a Lookup 1.x config is translated").build());
        options.addOption(Option.builder("h").longOpt("home").hasArg().argName("dir")
                .desc("Directory with static files (index.html) served at /").build());
        options.addOption(Option.builder().longOpt("help").desc("Show this help").build());
        return options;
    }

    /** Parses the command line; throws ParseException for unknown options or invalid numbers. */
    static StartupOptions parse(String[] args) throws ParseException {
        CommandLine cmd = new DefaultParser().parse(options(), args);
        StartupOptions result = new StartupOptions();
        result.setPort(integer(cmd, "port"));
        result.setDataPath(cmd.getOptionValue("data"));
        result.setMaxBufferedDocs(integer(cmd, "max-buffered-docs"));
        result.setLogInterval(integer(cmd, "log-interval"));
        result.setFormatTemplate(cmd.getOptionValue("format-template"));
        result.setConfigFile(cmd.getOptionValue("config"));
        result.setHome(cmd.getOptionValue("home"));
        return result;
    }

    private static Integer integer(CommandLine cmd, String option) throws ParseException {
        String value = cmd.getOptionValue(option);
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new ParseException("--" + option + " needs a number, got '" + value + "'");
        }
    }

    public static void main(String[] args) throws Exception {
        for (String arg : args) {
            if ("--help".equals(arg)) {
                new HelpFormatter().printHelp("java -jar lookup.jar", options(), true);
                return;
            }
        }

        StartupOptions options;
        try {
            options = parse(args);
        } catch (ParseException e) {
            System.err.println(e.getMessage());
            new HelpFormatter().printHelp("java -jar lookup.jar", options(), true);
            System.exit(2);
            return;
        }

        LookupServer server = new LookupServer(options);
        try {
            server.start();
        } catch (ConfigurationException e) {
            logger.error("Cannot start: " + server.getConfigSource() + " is invalid");
            for (String error : e.getResult().getErrors()) {
                logger.error("  " + error);
            }
            server.stop();
            System.exit(1);
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                server.stop();
            } catch (Exception e) {
                logger.warn("Error while stopping", e);
            }
        }));
        server.join();
    }
}
