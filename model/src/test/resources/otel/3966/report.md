# Architecture change

1 node changed; anchors moved on 2 edges.

## Nodes

- changed `service recommendation on java`
  - tech: `python` → `java`
  - `at compose.yaml | recommendation:`
  - `on java at src/recommendation/build.gradle | id 'java'`

## Anchors moved

- `recommendation call flagd`
  - removed `at src/recommendation/recommendation_server.py | api.set_provider(FlagdProvider(host=os.environ.get('FLAGD_HOST', 'flagd'), port=os.environ.get('FLAGD_PORT', 8013)))`
  - added `at src/recommendation/src/main/java/oteldemo/recommendation/FeatureFlagConfiguration.java | return new FlagdProvider(FlagdOptions.builder().openTelemetry(openTelemetry).build());`
- `recommendation call product-catalog`
  - removed `at src/recommendation/recommendation_server.py | product_catalog_stub = demo_pb2_grpc.ProductCatalogServiceStub(pc_channel)`
  - added `at src/recommendation/src/main/java/oteldemo/recommendation/RecommendationApplication.java | @ImportGrpcClients(target = "product-catalog", types = ProductCatalogServiceBlockingStub.class)`
