package org.dbpedia.lookup.indexer;

import java.util.function.Supplier;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.DelegatingAnalyzerWrapper;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.dbpedia.lookup.Constants;
import org.dbpedia.lookup.config.FieldDefinition;
import org.dbpedia.lookup.config.LookupConfiguration;

/**
 * The analyzer of the index writer. The writer is created once, so instead of a fixed per-field
 * map this wrapper looks up each field's type in a configuration snapshot when a field is
 * analyzed: the snapshot of the running index operation if there is one, otherwise the current one.
 */
public class FieldAnalyzer extends DelegatingAnalyzerWrapper {

    private final Supplier<LookupConfiguration> configuration;

    private final Analyzer standard = new StandardAnalyzer();

    private final Analyzer string = new StringPhraseAnalyzer();

    private final Analyzer ngram = new NGramAnalyzer();

    private final Analyzer uri = new UriAnalyzer();

    public FieldAnalyzer(Supplier<LookupConfiguration> configuration) {
        super(PER_FIELD_REUSE_STRATEGY);
        this.configuration = configuration;
    }

    @Override
    protected Analyzer getWrappedAnalyzer(String fieldName) {
        LookupConfiguration snapshot = configuration.get();
        FieldDefinition field = snapshot == null ? null : snapshot.getField(fieldName);
        if (field == null) {
            return standard;
        }
        switch (field.getType()) {
            case Constants.CONFIG_FIELD_TYPE_STRING:
                return string;
            case Constants.CONFIG_FIELD_TYPE_NGRAM:
                return ngram;
            case Constants.CONFIG_FIELD_TYPE_URI:
                return uri;
            default:
                return standard;
        }
    }

    @Override
    public void close() {
        standard.close();
        string.close();
        ngram.close();
        uri.close();
        super.close();
    }
}
