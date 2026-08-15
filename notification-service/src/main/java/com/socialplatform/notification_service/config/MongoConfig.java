package com.socialplatform.notification_service.config;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import org.bson.UuidRepresentation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.config.AbstractMongoClientConfiguration;

@Configuration
public class MongoConfig extends AbstractMongoClientConfiguration {

    // application.yml dosyasındaki URI'yi buraya çekiyoruz (şifre ve kullanıcı adı dahil)
    @Value("${spring.data.mongodb.uri}")
    private String mongoUri;

    @Override
    protected String getDatabaseName() {
        // Veritabanı adınızı buraya açıkça yazıyoruz
        return "social_platform_notifications";
    }

    @Override
    protected void configureClientSettings(MongoClientSettings.Builder builder) {
        // Hem kimlik doğrulama ayarlarını (URI üzerinden) hem de UUID ayarını aynı anda MongoDB'ye zorluyoruz
        builder.applyConnectionString(new ConnectionString(mongoUri))
                .uuidRepresentation(UuidRepresentation.STANDARD);
    }
}