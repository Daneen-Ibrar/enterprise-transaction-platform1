package com.enterprise.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.Callable;

@Command(name = "payflow", mixinStandardHelpOptions = true, version = "payflow 1.0",
        description = "Operator CLI for PayFlow", subcommands = {
        PayFlowCli.Tenants.class,
        PayFlowCli.Features.class,
        PayFlowCli.Dlq.class,
        PayFlowCli.Plans.class
})
public class PayFlowCli implements Callable<Integer> {

    @Option(names = {"-u", "--url"}, defaultValue = "https://potential-parakeet-gx7rj5w94q4p3v5v4-8080.app.github.dev", description = "Base URL")
    static String baseUrl;

    @Option(names = {"-k", "--key"}, required = true, description = "API Key")
    static String apiKey;

    static final HttpClient client = HttpClient.newHttpClient();
    static final ObjectMapper mapper = new ObjectMapper();

    public static void main(String[] args) {
        int exitCode = new CommandLine(new PayFlowCli()).execute(args);
        System.exit(exitCode);
    }

    @Override
    public Integer call() {
        CommandLine.usage(this, System.out);
        return 0;
    }

    // --- Helpers ---
    static HttpResponse<String> request(String path, String method, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .header("X-API-Key", apiKey)
                .header("Content-Type", "application/json");
        
        if (body != null) builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        else builder.method(method, HttpRequest.BodyPublishers.noBody());
        
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    static void printJson(String json) throws Exception {
        JsonNode node = mapper.readTree(json);
        System.out.println(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(node));
    }

    // --- Subcommands ---
    @Command(name = "tenants", description = "Manage tenants", subcommands = {
        TenantsList.class, TenantsGet.class
    })
    static class Tenants implements Callable<Integer> {
        public Integer call() { return 0; }
    }

    @Command(name = "list", description = "List all tenants")
    static class TenantsList implements Callable<Integer> {
        public Integer call() throws Exception {
            var res = request("/api/v2/tenants", "GET", null);
            printJson(res.body());
            return res.statusCode() == 200 ? 0 : 1;
        }
    }

    @Command(name = "get", description = "Get tenant by ID")
    static class TenantsGet implements Callable<Integer> {
        @Parameters(index = "0", description = "Tenant ID") Long id;
        public Integer call() throws Exception {
            var res = request("/api/v2/tenants/" + id, "GET", null);
            printJson(res.body());
            return res.statusCode() == 200 ? 0 : 1;
        }
    }

    @Command(name = "features", description = "Manage features", subcommands = {
        FeaturesList.class, FeaturesToggle.class
    })
    static class Features implements Callable<Integer> {
        public Integer call() { return 0; }
    }

    @Command(name = "list", description = "List flags for current tenant")
    static class FeaturesList implements Callable<Integer> {
        public Integer call() throws Exception {
            var res = request("/api/v2/features", "GET", null);
            printJson(res.body());
            return res.statusCode() == 200 ? 0 : 1;
        }
    }

    @Command(name = "toggle", description = "Toggle a feature")
    static class FeaturesToggle implements Callable<Integer> {
        @Parameters(index = "0", description = "Flag name") String name;
        @Parameters(index = "1", description = "true or false") Boolean enabled;
        public Integer call() throws Exception {
            var body = mapper.writeValueAsString(java.util.Map.of("enabled", enabled));
            var res = request("/api/v2/features/" + name, "PUT", body);
            printJson(res.body());
            return res.statusCode() == 200 ? 0 : 1;
        }
    }

    @Command(name = "dlq", description = "DLQ operations", subcommands = {
        DlqList.class, DlqRetry.class
    })
    static class Dlq implements Callable<Integer> {
        public Integer call() { return 0; }
    }

    @Command(name = "list", description = "List pending DLQ entries")
    static class DlqList implements Callable<Integer> {
        public Integer call() throws Exception {
            var res = request("/api/v2/dlq", "GET", null);
            printJson(res.body());
            return res.statusCode() == 200 ? 0 : 1;
        }
    }

    @Command(name = "retry", description = "Retry a DLQ entry")
    static class DlqRetry implements Callable<Integer> {
        @Parameters(index = "0", description = "DLQ Entry ID") Long id;
        public Integer call() throws Exception {
            var res = request("/api/v2/dlq/" + id + "/retry", "POST", "");
            printJson(res.body());
            return res.statusCode() == 200 ? 0 : 1;
        }
    }

    @Command(name = "plans", description = "Manage plans", subcommands = {
        PlansList.class
    })
    static class Plans implements Callable<Integer> {
        public Integer call() { return 0; }
    }

    @Command(name = "list", description = "List platform plans")
    static class PlansList implements Callable<Integer> {
        public Integer call() throws Exception {
            var res = request("/api/v2/plans", "GET", null);
            printJson(res.body());
            return res.statusCode() == 200 ? 0 : 1;
        }
    }
}