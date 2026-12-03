package org.dbpedia.lookup.indexer;

import java.io.Closeable;
import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.LatLonDocValuesField;
import org.apache.lucene.document.LatLonPoint;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.document.NumericDocValuesField;
import org.apache.lucene.document.SortedDocValuesField;
import org.apache.lucene.document.SortedSetDocValuesField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexableField;
import org.apache.lucene.index.MultiBits;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.util.Bits;
import org.apache.lucene.util.BytesRef;
import org.dbpedia.lookup.Constants;
import org.dbpedia.lookup.TimeUtils;
import org.dbpedia.lookup.config.FieldDefinition;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The documents an index run changes. A document is loaded once from the index, its typed fields
 * are restored from the stored values using the field definitions, the fields the run refills are
 * removed ("strip"), and the run's values are added ("fill"). {@link #flush()} writes the
 * documents back and deletes the ones that are left with nothing but their id.
 */
final class DocumentSession implements Closeable {

    private static final Logger logger = LoggerFactory.getLogger(DocumentSession.class);

    /** Write cached documents after this many, to bound memory on large runs. */
    static final int BATCH_SIZE = 50_000;

    private final IndexWriter writer;

    private final LookupConfiguration configuration;

    private Set<String> strip;

    /** Ids already stripped and written in an earlier batch: not stripped again on reload. */
    private final Set<String> stripped = new HashSet<>();

    /** Ids whose document exists in the index. */
    private final Set<String> existing = new HashSet<>();

    private final Map<String, Document> cache = new LinkedHashMap<>();

    private DirectoryReader reader;

    private IndexSearcher searcher;

    private int written;

    private int deleted;

    private int invalidValues;

    DocumentSession(IndexWriter writer, LookupConfiguration configuration, Set<String> strip) throws IOException {
        this.writer = writer;
        this.configuration = configuration;
        this.strip = new HashSet<>(strip);
        reopen();
    }

    private void reopen() throws IOException {
        DirectoryReader fresh = reader == null ? DirectoryReader.open(writer) : DirectoryReader.openIfChanged(reader, writer);
        if (fresh != null) {
            if (reader != null) {
                reader.close();
            }
            reader = fresh;
            searcher = new IndexSearcher(reader);
        }
    }

    /**
     * Strips the refilled fields from every document in the index at once, for runs over all
     * documents. Later loads need no stripping.
     */
    void stripAll() throws IOException {
        if (strip.isEmpty()) {
            return;
        }
        StoredFields storedFields = reader.storedFields();
        Bits live = MultiBits.getLiveDocs(reader);
        for (int i = 0; i < reader.maxDoc(); i++) {
            if (live != null && !live.get(i)) {
                continue;
            }
            Document document = restore(storedFields.document(i));
            String id = document.get(Constants.FIELD_DOCUMENT_ID);
            if (id == null) {
                continue;
            }
            existing.add(id);
            if (hasOnlyId(document)) {
                // Kept until the end: deleted unless the fill adds values again
                cache.put(id, document);
            } else {
                writer.updateDocument(idTerm(id), document);
            }
        }
        strip = Set.of();
        reopen();
    }

    /** Loads the documents so that they are stripped, and deleted if the fill adds nothing. */
    void touch(Iterable<String> ids) throws IOException {
        for (String id : ids) {
            document(id);
        }
    }

    /** Adds a value to the field of a document, stored according to the field's type. */
    void add(String id, String field, String type, String value) throws IOException {
        Document document = document(id);
        if (!Values.add(document, field, type, value)) {
            invalidValues++;
            if (invalidValues <= 10) {
                logger.warn("Skipping value for <" + id + "> " + field + " (" + type + "): " + value);
            }
        }
    }

    private Document document(String id) throws IOException {
        Document document = cache.get(id);
        if (document != null) {
            return document;
        }
        if (cache.size() >= BATCH_SIZE) {
            writeBatch();
        }
        document = load(id);
        if (document == null) {
            document = new Document();
            Values.addId(document, id);
        } else {
            existing.add(id);
        }
        cache.put(id, document);
        return document;
    }

    private Document load(String id) throws IOException {
        TopDocs hits = searcher.search(new TermQuery(idTerm(id)), 1);
        if (hits.scoreDocs.length == 0) {
            return null;
        }
        Document stored = reader.storedFields().document(hits.scoreDocs[0].doc);
        if (stripped.contains(id)) {
            Set<String> saved = strip;
            strip = Set.of();
            try {
                return restore(stored);
            } finally {
                strip = saved;
            }
        }
        return restore(stored);
    }

    /** Rebuilds a stored document with typed fields, without the fields being refilled. */
    private Document restore(Document stored) {
        Document document = new Document();
        String id = stored.get(Constants.FIELD_DOCUMENT_ID);
        if (id != null) {
            Values.addId(document, id);
        }
        for (IndexableField field : stored.getFields()) {
            String name = field.name();
            if (Constants.FIELD_DOCUMENT_ID.equals(name) || strip.contains(name)) {
                continue;
            }
            FieldDefinition definition = configuration.getField(name);
            String type = definition == null ? Constants.CONFIG_FIELD_TYPE_TEXT : definition.getType();
            String value = field.numericValue() != null ? field.numericValue().toString() : field.stringValue();
            if (value != null) {
                Values.add(document, name, type, value);
            }
        }
        return document;
    }

    /** Writes the cached documents that have values and keeps the others for the end. */
    private void writeBatch() throws IOException {
        Map<String, Document> kept = new LinkedHashMap<>();
        for (Map.Entry<String, Document> entry : cache.entrySet()) {
            if (hasOnlyId(entry.getValue())) {
                kept.put(entry.getKey(), entry.getValue());
            } else {
                writer.updateDocument(idTerm(entry.getKey()), entry.getValue());
                if (!strip.isEmpty()) {
                    stripped.add(entry.getKey());
                }
                existing.add(entry.getKey());
                written++;
            }
        }
        cache.clear();
        cache.putAll(kept);
        reopen();
    }

    /** Writes all documents; deletes those with nothing but their id. */
    void flush() throws IOException {
        for (Map.Entry<String, Document> entry : cache.entrySet()) {
            String id = entry.getKey();
            if (hasOnlyId(entry.getValue())) {
                if (existing.contains(id)) {
                    writer.deleteDocuments(idTerm(id));
                    deleted++;
                }
            } else {
                writer.updateDocument(idTerm(id), entry.getValue());
                written++;
            }
        }
        cache.clear();
    }

    int getWritten() {
        return written;
    }

    int getDeleted() {
        return deleted;
    }

    int getInvalidValues() {
        return invalidValues;
    }

    @Override
    public void close() throws IOException {
        if (reader != null) {
            reader.close();
        }
    }

    private static boolean hasOnlyId(Document document) {
        for (IndexableField field : document.getFields()) {
            if (!Constants.FIELD_DOCUMENT_ID.equals(field.name())) {
                return false;
            }
        }
        return true;
    }

    static Term idTerm(String id) {
        return new Term(Constants.FIELD_DOCUMENT_ID, id);
    }

    /** How values are stored per field type. */
    static final class Values {

        private Values() {
        }

        static void addId(Document document, String id) {
            document.add(new StringField(Constants.FIELD_DOCUMENT_ID, id, Field.Store.YES));
            document.add(new SortedDocValuesField(Constants.FIELD_DOCUMENT_ID, new BytesRef(id)));
        }

        /** Adds the value unless the field already has it; false if the value is invalid for the type. */
        static boolean add(Document document, String field, String type, String value) {
            if (type == null) {
                type = Constants.CONFIG_FIELD_TYPE_TEXT;
            }
            for (IndexableField existing : document.getFields(field)) {
                if (value.equals(existing.stringValue())) {
                    return true;
                }
            }
            try {
                switch (type) {
                    case Constants.CONFIG_FIELD_TYPE_NUMERIC: {
                        long number = Long.parseLong(value.trim());
                        document.removeFields(field);
                        document.add(new StoredField(field, number));
                        document.add(new LongPoint(field, number));
                        document.add(new NumericDocValuesField(field, number));
                        return true;
                    }
                    case Constants.CONFIG_FIELD_TYPE_TIME: {
                        Instant instant = Instant.parse(TimeUtils.GetISO8601Z(value.trim()));
                        long millis = instant.toEpochMilli();
                        document.removeFields(field);
                        document.add(new StoredField(field, instant.toString()));
                        document.add(new LongPoint(field, millis));
                        document.add(new NumericDocValuesField(field, millis));
                        return true;
                    }
                    case Constants.CONFIG_FIELD_TYPE_GEO: {
                        String latLon = toLatLon(value.trim());
                        String[] parts = latLon.split(",");
                        if (parts.length != 2) {
                            return false;
                        }
                        double lat = Double.parseDouble(parts[0].trim());
                        double lon = Double.parseDouble(parts[1].trim());
                        document.removeFields(field);
                        document.add(new StoredField(field, latLon));
                        document.add(new LatLonPoint(field, lat, lon));
                        document.add(new LatLonDocValuesField(field, lat, lon));
                        return true;
                    }
                    case Constants.CONFIG_FIELD_TYPE_STORED:
                        document.add(new StoredField(field, value));
                        return true;
                    case Constants.CONFIG_FIELD_TYPE_STORED_SORTED:
                        document.add(new StoredField(field, value));
                        document.add(new SortedSetDocValuesField(field, new BytesRef(value)));
                        return true;
                    case Constants.CONFIG_FIELD_TYPE_STRING:
                    case Constants.CONFIG_FIELD_TYPE_URI:
                        document.add(new StringField(field, value, Field.Store.YES));
                        return true;
                    default:
                        document.add(new TextField(field, value, Field.Store.YES));
                        return true;
                }
            } catch (NumberFormatException | DateTimeParseException e) {
                return false;
            }
        }

        /** Accepts "lat,lon" and WKT "Point(lon lat)". */
        static String toLatLon(String value) {
            String lower = value.toLowerCase();
            if (!lower.startsWith("point(") || !value.endsWith(")")) {
                return value;
            }
            String[] parts = value.substring(6, value.length() - 1).trim().split("\\s+");
            if (parts.length != 2) {
                return value;
            }
            double lon = Double.parseDouble(parts[0]);
            double lat = Double.parseDouble(parts[1]);
            return lat + ", " + lon;
        }
    }
}
