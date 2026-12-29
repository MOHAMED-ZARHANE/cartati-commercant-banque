package com.bankati.acquirer.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.Response;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.SimpleValidationReportFormat;
import com.atlassian.oai.validator.report.ValidationReport;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;

/** Un fichier du dossier contracts, pour vérifier une demande et sa réponse. */
class Contract {

    private final OpenApiInteractionValidator validator;

    Contract(String fileName) {
        ParseOptions options = new ParseOptions();
        options.setResolve(true);
        options.setResolveFully(true);
        options.setResolveCombinators(false);
        OpenAPI api = new OpenAPIV3Parser()
                .read(Path.of("..", "contracts", fileName).toAbsolutePath().normalize().toString(), null, options);
        api.getPaths().values().stream()
                .flatMap(path -> path.readOperations().stream())
                .filter(operation -> operation.getRequestBody() != null)
                .flatMap(operation -> operation.getRequestBody().getContent().values().stream())
                .forEach(content -> removeDiscriminators(content.getSchema()));

        this.validator = OpenApiInteractionValidator.createFor(api)
                .withLevelResolver(LevelResolver.create()
                        // Le jeton de service n'existe pas encore. Enlever cette ligne quand user-service le donnera.
                        .withLevel("validation.request.security.missing", ValidationReport.Level.IGNORE)
                        .build())
                .build();
    }

    void check(Request request, Response response) {
        ValidationReport report = validator.validate(request, response);
        assertThat(report.hasErrors())
                .withFailMessage(() -> request.getMethod() + " " + request.getPath() + "\n"
                        + SimpleValidationReportFormat.getInstance().apply(report))
                .isFalse();
    }

    /**
     * La bibliothèque ne sait pas lire un discriminator qui pointe vers un autre fichier (common.yaml).
     * On ne perd rien : chaque choix du oneOf fixe déjà son propre "type".
     */
    private static void removeDiscriminators(Schema<?> schema) {
        schema.setDiscriminator(null);
        @SuppressWarnings("rawtypes")
        Map<String, Schema> properties = schema.getProperties();
        if (properties != null) {
            properties.values().forEach(property -> property.setDiscriminator(null));
        }
    }
}
