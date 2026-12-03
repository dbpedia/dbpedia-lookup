package org.dbpedia.lookup.indexer;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.LatLonDocValuesField;
import org.apache.lucene.document.LatLonPoint;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.document.NumericDocValuesField;
import org.apache.lucene.document.SortedDocValuesField;
import org.apache.lucene.document.SortedSetDocValuesField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexableField;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.util.BytesRef;
import org.dbpedia.lookup.Constants;
import org.dbpedia.lookup.config.IndexField;
import org.dbpedia.lookup.config.LookupConfig;
import org.dbpedia.lookup.config.LookupField;
import org.dbpedia.lookup.TimeUtils;
import org.slf4j.Logger;

public class LuceneIndexWriter {

	private IndexWriter indexWriter;

	private IndexSearcher searcher;

	private Logger logger;

	private ConcurrentHashMap<String, Document> documentCache;

	private String lastDocument = null;

	private String lastValue = null;

	private LookupConfig config;


	public LuceneIndexWriter(Logger logger, IndexWriter indexWriter, LookupConfig config) throws IOException {
		
		this.logger = logger;
		this.indexWriter = indexWriter;
		this.config = config;

		// Create a document cache to keep documents in between commits to the lucene structure
		documentCache = new ConcurrentHashMap<String, Document>();
		// Create the writer and searcher
		try {
			searcher = new IndexSearcher(DirectoryReader.open(indexWriter.getDirectory()));
		} catch(IOException exception) {
			searcher = null;
		}
	}

	/*
	public LuceneIndexWriter(IndexConfig indexConfig, Logger logger) {

		this.logger = logger;
		this.indexConfig = indexConfig;
		this.targetPath = indexConfig.getIndexPath(); 

		// Create a document cache to keep documents in between commits to the lucene structure
		documentCache = new ConcurrentHashMap<String, Document>();


		try {
			// Open the target directory
			targetDirectory = FSDirectory.open(Paths.get(targetPath));

			File file = new File(this.indexPath);
			file.mkdirs();

		} catch (IndexNotFoundException e) {
			return;
		} catch (IOException e) {
			cleanUp();
			e.printStackTrace();
			return;
		}
	}  */

	/*
	public void purge() {
		try {
			indexWriter.close();
			// Remove lock file
			File lockFile = new File(indexPath + lockFileName);
			lockFile.delete();

			File targetFile = new File(indexPath);
			FileUtils.cleanDirectory(targetFile);

			
			indexWriter = new IndexWriter(indexDirectory, createWriterConfig(maxBufferedDocs));
			searcher = new IndexSearcher(DirectoryReader.open(indexDirectory));

		} catch (IOException e) {
			e.printStackTrace();
		}
	}*/

	public void clear() {
		try {
			// DELETUS!
			indexWriter.deleteAll();
			// Commit the changes
			commit();
		} catch (IOException e) {
			e.printStackTrace();
		}

	}
	
	public void indexResult(ResultSet result, IndexField path) {

		int k = 0;

		while (result.hasNext()) {

			QuerySolution entry = result.next();
			RDFNode documentNode = entry.get(path.getDocumentVariable());
			RDFNode fieldValueNode = entry.get(path.getFieldName());

			lastDocument = documentNode.toString();

			if (fieldValueNode.isLiteral()) {
				lastValue = fieldValueNode.asLiteral().getString();
			} else {
				lastValue = fieldValueNode.toString();
			}

			indexField(lastDocument, path, lastValue);

			if(config.getLogInterval() == 0) {
				logger.info("Binding " + k + ": [" + lastDocument + "] -> \"" + lastValue + "\"");
			} else if (k % config.getLogInterval() == 0) {
				logger.info("Binding " + k + ": [" + lastDocument + "] -> \"" + lastValue + "\"");
			}

			k++;
		}
	}

	public void indexField(String documentId, IndexField indexField, String valueString) {

		String field = indexField.getFieldName();
		String fieldType = indexField.getType();

		if (fieldType != null) {
			fieldType = fieldType.toLowerCase();
		} else {
			
			LookupField lookupField = config.getLookupField(field);

			if(lookupField != null && lookupField.getType() != null) {
				fieldType = lookupField.getType();
			} else {
				fieldType = Constants.CONFIG_FIELD_TYPE_TEXT;
			}
		}

		try {
			Document doc = findDocument(documentId);
			
			if(valueString != null) {
				IndexableField[] existingFields = doc.getFields(field);

				for(IndexableField existingField : existingFields) {
					if(existingField != null && valueString.equals(existingField.stringValue())) {
						return;
					}
				}
			}
			
			switch (fieldType) {
				case Constants.CONFIG_FIELD_TYPE_NUMERIC:
					long value = Long.parseLong(valueString);
					doc.removeFields(field);
					doc.add(new StoredField(field, value));
					doc.add(new LongPoint(field, value));
					doc.add(new NumericDocValuesField(field, value));
					break;
				case Constants.CONFIG_FIELD_TYPE_TIME:
					try {
						// Attempt to parse ISO 8601 formatted datetime
						valueString = TimeUtils.GetISO8601Z(valueString);
						Instant instant = Instant.parse(valueString);
						long epochMillis = instant.toEpochMilli();
						doc.removeFields(field);
						doc.add(new StoredField(field, instant.toString()));
						doc.add(new LongPoint(field, epochMillis));
						doc.add(new NumericDocValuesField(field, epochMillis));
					} catch (DateTimeParseException e) {
						logger.warn("Failed to parse datetime value for <" + documentId + ">: " + valueString + ". Expecting ISO 8601 datetime string", e);
					}
					break;
				case Constants.CONFIG_FIELD_TYPE_GEO:
					try {
						valueString = ToLatLonString(valueString);
						// Expecting something like "52.5200,13.4050"
						String[] parts = valueString.split(",");
						if (parts.length == 2) {
							double lat = Double.parseDouble(parts[0].trim());
							double lon = Double.parseDouble(parts[1].trim());

							// Store original string (or lat/lon separately)
							doc.removeFields(field);
							doc.add(new StoredField(field, valueString));
							doc.add(new LatLonPoint(field, lat, lon));
							doc.add(new LatLonDocValuesField(field, lat, lon));
						} else {
							logger.warn("Invalid geo format for <" + documentId + ">: " + valueString);
						}
					} catch (NumberFormatException e) {
						logger.warn("Failed to parse geo coordinates for <" + documentId + ">: " + valueString, e);
					}
					break;
				case Constants.CONFIG_FIELD_TYPE_STORED:
					doc.add(new StoredField(field, valueString));
					break;
				case Constants.CONFIG_FIELD_TYPE_STRING:
					doc.add(new StringField(field, valueString, Field.Store.YES));
					break;
				case Constants.CONFIG_FIELD_TYPE_STORED_SORTED:
					doc.add(new StoredField(field, valueString));
					doc.add(new SortedSetDocValuesField(field, new BytesRef(valueString)));
					break;
				case Constants.CONFIG_FIELD_TYPE_URI:
					doc.add(new StringField(field, valueString, Field.Store.YES));
					break;
				default:
					doc.add(new TextField(field, valueString, Field.Store.YES));
					break;
			}
			
			indexWriter.updateDocument(new Term(Constants.FIELD_DOCUMENT_ID, documentId), doc);

		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	/**
	 * TODO: Add more checks here
	 * @param valueString
	 * @return
	 */
	private String ToLatLonString(String valueString) {
		// If the string doesn't start with "Point(", assume it's already in the correct format
		if (valueString == null || !valueString.startsWith("Point(")) {
			return valueString;  // Return as is if it doesn't need processing
		}
	
		// Remove "Point(" from the start and ")" from the end
		String coordinates = valueString.substring(6, valueString.length() - 1);
		
		// Split the string by space to separate latitude and longitude
		String[] parts = coordinates.split(" ");
		if (parts.length != 2) {
			throw new IllegalArgumentException("Invalid coordinate format: " + valueString);
		}
	
		// Parse latitude and longitude as doubles
		try {
			double lon = Double.parseDouble(parts[0].trim());  // Longitude is first
			double lat = Double.parseDouble(parts[1].trim());  // Latitude is second
	
			// Return the coordinates as a comma-separated string
			return lat + ", " + lon;
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Invalid number format in coordinates: " + valueString, e);
		}
	}
	

	private Document findDocument(String documentId) throws IOException {

		if(documentId == null) {
			return null;
		}

		if (documentCache.containsKey(documentId)) {
			return documentCache.get(documentId);
		}

		// First try: search the index
		Document document = getDocumentFromIndex(documentId);

		if (document == null) {
			// Second try: create new document
			document = new Document();

			document.add(new StringField(Constants.FIELD_DOCUMENT_ID, documentId, Field.Store.YES));
			document.add(new SortedDocValuesField(Constants.FIELD_DOCUMENT_ID, new BytesRef(documentId)));
		}

		// we touched the document, we might touch it again soon -> add to cache
		documentCache.put(documentId, document);
		return document;
	}

	private Document getDocumentFromIndex(String documentId) throws IOException {

		if (searcher == null) {
			return null;
		}

		Term documentIdTerm = new Term(Constants.FIELD_DOCUMENT_ID, documentId);
		TermQuery documentIdTermQuery = new TermQuery(documentIdTerm);

		TopDocs docs = searcher.search(documentIdTermQuery, 1);
 		StoredFields storedFields = searcher.storedFields();
 		
		if (docs.scoreDocs.length > 0) {

			ScoreDoc scoreDoc = docs.scoreDocs[0]; 
			Document document = storedFields.document(scoreDoc.doc);
				
			document.removeFields(Constants.FIELD_DOCUMENT_ID);
			document.add(new StringField(Constants.FIELD_DOCUMENT_ID, documentId, Field.Store.YES));
			document.add(new SortedDocValuesField(Constants.FIELD_DOCUMENT_ID, new BytesRef(documentId)));
			
			// Fetched document fields are all reset to default stored/text fields
			// Special fields such as the numeric fields have to be reset to their
			// respective type
			for (LookupField field : config.getLookupFields()) {

				String fieldType = field.getType();

				if (fieldType == null) {
					continue;
				}

				if(fieldType.contentEquals(Constants.CONFIG_FIELD_TYPE_STORED_SORTED)) {
					IndexableField[] storedSortedFields = document.getFields(field.getName());
					String fieldName = field.getName();
					document.removeFields(fieldName);

					for(IndexableField storedField : storedSortedFields) {
						String value = storedField.stringValue();
						// Re-add the field
						document.add(new StoredField(fieldName, value));
						document.add(new SortedSetDocValuesField(fieldName, new BytesRef(value)));
					}
				
				}

				// Remove all numeric/time index fields and re-add them to the document as
				// NumericDocValuesField / LongPoint (plus StoredField for retrieval)
				if (fieldType.contentEquals(Constants.CONFIG_FIELD_TYPE_NUMERIC)) {

					// Fetch the field with the given index field name (does not support
					// multi-values)
					IndexableField numericField = document.getField(field.getName());

					// Only do this if a field with the given field name exists
					if (numericField != null) {

						// Fetch the field long value
						long value = numericField.numericValue().longValue();

						// Remove all fields with the respective name
						document.removeFields(field.getName());

						// Re-add the field
						document.add(new NumericDocValuesField(field.getName(), value));
						document.add(new StoredField(field.getName(), value));
						document.add(new LongPoint(field.getName(), value));
					}
				}

				// Remove all numeric/time index fields and re-add them to the document as
				// NumericDocValuesField / LongPoint (plus StoredField for retrieval)
				if (fieldType.contentEquals(Constants.CONFIG_FIELD_TYPE_TIME)) {

					// Fetch the field with the given index field name (does not support
					// multi-values)
					IndexableField timeField = document.getField(field.getName());

					// Only do this if a field with the given field name exists
					if (timeField != null) {

						String value = null;

						try {
							// Fetch the field string value:
							value = timeField.stringValue();
							Instant instant = Instant.parse(value);
							long epochMillis = instant.toEpochMilli();

							// Remove all fields with the respective name
							document.removeFields(field.getName());

							// Re-add the fields
							document.add(new NumericDocValuesField(field.getName(), epochMillis));
							document.add(new StoredField(field.getName(), value));
							document.add(new LongPoint(field.getName(), epochMillis));
						} catch (DateTimeParseException e) {
							logger.warn("Danger! Fetched time field was not ISO 8601 for <" + documentId + ">: " + value, e);
						}
					}
				}

				// Remove and readd geo
				// LatLonDocValuesField / LatLonPoint (plus StoredField for retrieval)
				if (fieldType.contentEquals(Constants.CONFIG_FIELD_TYPE_GEO)) {
					IndexableField geoField = document.getField(field.getName());
				
					String value = null;

					if (geoField != null) {
						
						try {
							value = geoField.stringValue(); // Expecting "lat,lon"
							String[] parts = value.split(",");
							if (parts.length == 2) {
								double lat = Double.parseDouble(parts[0].trim());
								double lon = Double.parseDouble(parts[1].trim());
				
								document.removeFields(field.getName());
				
								// Re-add geo fields
								document.add(new LatLonPoint(field.getName(), lat, lon));
								document.add(new LatLonDocValuesField(field.getName(), lat, lon));
								document.add(new StoredField(field.getName(), value));
							}
						} catch (NumberFormatException e) {
							logger.warn("Danger! Fetched invalid geo field value for <" + documentId + ">: " + value, e);
						}
					}
				}

			}

			return document;
		}

		return null;
	}

	public void commit() {

		
		logger.info("=== COMMITING ===");

		try {
			indexWriter.commit();

			documentCache = new ConcurrentHashMap<String, Document>();
			searcher = new IndexSearcher(DirectoryReader.open(indexWriter.getDirectory()));
			System.gc();

		} catch (IOException e) {
			e.printStackTrace();
		}

	}

	public void finish() {
		
	}

	public void test() {

	}

	/**
	 * Drops documents from the index based on the specified values.
	 * 
	 * @param values An array of URIs representing the documents to drop from the index.
	 */
	public void drop(String[] values) {
		if (values == null || values.length == 0) {
			logger.info("No values provided for drop operation.");
			return;
		}

		try {
			for (String value : values) {
				logger.info("Dropping document with value: " + value);
				
				// Create a term query to find the document by the FIELD_DOCUMENT_ID
				Term term = new Term(Constants.FIELD_DOCUMENT_ID, value);
				indexWriter.deleteDocuments(term);
			}

			// Commit the changes to the index
			commit();
			logger.info("Drop operation completed successfully.");

		} catch (IOException e) {
			logger.error("An error occurred while dropping documents from the index.", e);
		}
	}

}
