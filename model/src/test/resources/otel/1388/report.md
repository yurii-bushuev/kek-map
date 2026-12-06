# Architecture change

1 node added, 3 nodes removed; 4 edges added, 6 edges removed.

## Nodes

- added `service flagd`
  - `at docker-compose.yml | flagd:`
- removed `service featureflagservice as FeatureFlagService on elixir`
  - `at docker-compose.yml | featureflagservice:`
  - `on elixir at src/featureflagservice/mix.exs | elixir: "~> 1.14",`
- removed `store ffs on postgres`
  - `at docker-compose.yml | ffspostgres:5432/ffs`
  - `on postgres at src/ffspostgres/Dockerfile | FROM postgres:16.1-alpine`
- removed `actor operator`

## Edges

### Added

- `adservice call flagd`
  - `at src/adservice/src/main/java/oteldemo/AdService.java | FlagdProvider flagdProvider = new FlagdProvider(options);`
  - `at .env | FLAGD_HOST=flagd`
- `cartservice call flagd`
  - `at src/cartservice/src/Program.cs | var flagdProvider = new FlagdProvider();`
  - `at .env | FLAGD_HOST=flagd`
- `productcatalogservice call flagd`
  - `at src/productcatalogservice/main.go | openfeature.SetProvider(flagd.NewProvider())`
  - `at .env | FLAGD_HOST=flagd`
- `recommendationservice call flagd`
  - `at src/recommendationservice/recommendation_server.py | api.set_provider(FlagdProvider(host=os.environ.get('FLAGD_HOST', 'flagd'), port=os.environ.get('FLAGD_PORT', 8013)))`
  - `at .env | FLAGD_HOST=flagd`

### Removed

- `adservice call featureflagservice`
  - `at src/adservice/src/main/java/oteldemo/AdService.java | oteldemo.FeatureFlagServiceGrpc.newBlockingStub(`
  - `at .env | FEATURE_FLAG_GRPC_SERVICE_ADDR=featureflagservice:${FEATURE_FLAG_GRPC_SERVICE_PORT}`
- `cartservice call featureflagservice`
  - `at src/cartservice/src/featureflags/FeatureFlagHelper.cs | _featureFlagServiceClient = new FeatureFlagService.FeatureFlagServiceClient(channel);`
  - `at .env | FEATURE_FLAG_GRPC_SERVICE_ADDR=featureflagservice:${FEATURE_FLAG_GRPC_SERVICE_PORT}`
- `featureflagservice write ffs`
  - `at src/featureflagservice/lib/featureflagservice/application.ex | Featureflagservice.Repo,`
  - `at docker-compose.yml | ffspostgres:5432/ffs`
- `productcatalogservice call featureflagservice`
  - `at src/productcatalogservice/main.go | ffResponse, err := pb.NewFeatureFlagServiceClient(conn).GetFlag(ctx, &pb.GetFlagRequest{`
  - `at .env | FEATURE_FLAG_GRPC_SERVICE_ADDR=featureflagservice:${FEATURE_FLAG_GRPC_SERVICE_PORT}`
- `recommendationservice call featureflagservice`
  - `at src/recommendationservice/recommendation_server.py | feature_flag_stub = demo_pb2_grpc.FeatureFlagServiceStub(ff_channel)`
  - `at .env | FEATURE_FLAG_GRPC_SERVICE_ADDR=featureflagservice:${FEATURE_FLAG_GRPC_SERVICE_PORT}`
- `operator call featureflagservice via frontendproxy`
  - `at src/frontendproxy/envoy.tmpl.yaml | - match: { prefix: "/feature" }`
  - `at .env | FEATURE_FLAG_SERVICE_HOST=feature-flag-service`
