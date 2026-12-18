package com.socialplatform.messaging_service.config;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import org.bson.UuidRepresentation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.config.AbstractMongoClientConfiguration;

@Configuration
public class MongoConfig extends AbstractMongoClientConfiguration {

    private final ConnectionString connectionString;

    public MongoConfig(@Value("${app.mongodb.uri}") String uri) {
        this.connectionString = new ConnectionString(uri);
    }

    /** Veritabanı adı URI'den okunur (önceden yanlışlıkla notification DB'sine yazılıyordu). */
    @Override
    protected String getDatabaseName() {
        String db = connectionString.getDatabase();
        return db != null ? db : "social_platform_messaging";
    }

    @Override
    protected void configureClientSettings(MongoClientSettings.Builder builder) {
        builder.applyConnectionString(connectionString).uuidRepresentation(UuidRepresentation.STANDARD);
    }

    /** İndeksler {@link MongoSchemaInitializer} ile açıkça (ve veri göçünden SONRA) oluşturulur. */
    @Override
    protected boolean autoIndexCreation() {
        return false;
    }
}
