import Config

# config/runtime.exs is executed for all environments, including
# during releases. It is executed after compilation and before the
# system starts, so it is typically used to load production configuration
# and secrets from environment variables or elsewhere. Do not define
# any compile-time configuration in here, as it won't be applied.
# The block below contains prod specific runtime configuration.

# Start the phoenix server if environment is set and running in a release
if System.get_env("PHX_SERVER") && System.get_env("RELEASE_NAME") do
  config :room_sanctum, RoomSanctumWeb.Endpoint, server: true
  config :room_hermes, RoomHermesWeb.Endpoint, server: true
end

if config_env() == :prod do
  # The secret key base is used to sign/encrypt cookies and other secrets.
  # A default value is used in config/dev.exs and config/test.exs but you
  # want to use a different value for prod and you most likely don't want
  # to check this value into version control, so we use an environment
  # variable instead.
  secret_key_base =
    System.get_env("SECRET_KEY_BASE") ||
      raise """
      environment variable SECRET_KEY_BASE is missing.
      You can generate one by calling: mix phx.gen.secret
      """

  # ## Using releases
  #
  # If you are doing OTP releases, you need to instruct Phoenix
  # to start each relevant endpoint:
  #
  #     config :room_hermes, RoomHermesWeb.Endpoint, server: true
  #
  # Then you can assemble a release by calling `mix release`.
  # See `mix help release` for more information.

  # ## Configuring the mailer
  #
  # In production you need to configure the mailer to use a different adapter.
  # Also, you may need to configure the Swoosh API client of your choice if you
  # are not using SMTP. Here is an example of the configuration:
  #
  #     config :room_hermes, RoomHermes.Mailer,
  #       adapter: Swoosh.Adapters.Mailgun,
  #       api_key: System.get_env("MAILGUN_API_KEY"),
  #       domain: System.get_env("MAILGUN_DOMAIN")
  #
  # For this example you need include a HTTP client required by Swoosh API client.
  # Swoosh supports Hackney and Finch out of the box:
  #
  #     config :swoosh, :api_client, Swoosh.ApiClient.Hackney
  #
  # See https://hexdocs.pm/swoosh/Swoosh.html#module-installation for details.

  database_url =
    System.get_env("DATABASE_URL") ||
      raise """
      environment variable DATABASE_URL is missing.
      For example: ecto://USER:PASS@HOST/DATABASE
      """

  maybe_ipv6 = if System.get_env("ECTO_IPV6"), do: [:inet6], else: []

  config :room_sanctum,
         RoomSanctum.Repo,
         # ssl: true,
         url: database_url,
         pool_size: String.to_integer(System.get_env("POOL_SIZE") || "10"),
         socket_options: maybe_ipv6,
         types: RoomSanctum.PostgresTypes

  config :room_hermes,
         RoomHermes.Repo,
         # ssl: true,
         url: database_url,
         pool_size: String.to_integer(System.get_env("POOL_SIZE") || "10"),
         socket_options: maybe_ipv6

  # The secret key base is used to sign/encrypt cookies and other secrets.
  # A default value is used in config/dev.exs and config/test.exs but you
  # want to use a different value for prod and you most likely don't want
  # to check this value into version control, so we use an environment
  # variable instead.
  secret_key_base =
    System.get_env("SECRET_KEY_BASE") ||
      raise """
      environment variable SECRET_KEY_BASE is missing.
      You can generate one by calling: mix phx.gen.secret
      """

  host = System.get_env("PHX_HOST") || "example.com"
  sport = String.to_integer(System.get_env("SPORT") || "4000")
  hport = String.to_integer(System.get_env("HPORT") || "4001")

  config :room_sanctum,
         RoomSanctumWeb.Endpoint,
         url: [
           host: host,
           port: 443
         ],
         http: [
           # Enable IPv6 and bind on all interfaces.
           # Set it to  {0, 0, 0, 0, 0, 0, 0, 1} for local network only access.
           # See the documentation on https://hexdocs.pm/plug_cowboy/Plug.Cowboy.html
           # for details about using IPv6 vs IPv4 and loopback vs public addresses.
           ip: {0, 0, 0, 0, 0, 0, 0, 0},
           port: sport,
           # HTTP/1.1 only. Traefik talks to the pod in 1.1, so nothing here
           # needs HTTP/2, and a clear listener otherwise takes it from anyone
           # in the cluster -- which is where cowlib's unbounded HPACK
           # header-list decoding (CVE-2026-113431, no fixed release yet) is.
           protocol_options: [protocols: [:http]]
         ],
         secret_key_base: secret_key_base

  config :room_hermes,
         RoomHermesWeb.Endpoint,
         url: [
           host: host,
           port: 444
         ],
         http: [
           # Enable IPv6 and bind on all interfaces.
           # Set it to  {0, 0, 0, 0, 0, 0, 0, 1} for local network only access.
           # See the documentation on https://hexdocs.pm/plug_cowboy/Plug.Cowboy.html
           # for details about using IPv6 vs IPv4 and loopback vs public addresses.
           ip: {0, 0, 0, 0, 0, 0, 0, 0},
           port: hport,
           # HTTP/1.1 only. Traefik talks to the pod in 1.1, so nothing here
           # needs HTTP/2, and a clear listener otherwise takes it from anyone
           # in the cluster -- which is where cowlib's unbounded HPACK
           # header-list decoding (CVE-2026-113431, no fixed release yet) is.
           protocol_options: [protocols: [:http]]
         ],
         secret_key_base: secret_key_base

  config :amqp,
    connections: [
      default: [url: System.get_env("RABBIT_URL")]
    ],
    channels: [
      default: [connection: :default]
    ]

  # Counting an Ankyra's subscribers needs the management API rather than AMQP.
  # Credentials are the broker's own default user -- the operator writes it to
  # the rabbitmq-default-user secret and tags it administrator -- so this reuses
  # what RABBIT_URL is already built from rather than asking for a second
  # account. Left unset, the detail page says "checking" instead of lying about
  # having no subscribers.
  config :room_sanctum, :rabbit_mgmt,
    url: System.get_env("RABBIT_MGMT_URL"),
    username: System.get_env("AMQP_USER"),
    password: System.get_env("AMQP_PASS"),
    vhost: System.get_env("RABBIT_VHOST", "/")

  # ## Using releases
  #
  # If you are doing OTP releases, you need to instruct Phoenix
  # to start each relevant endpoint:
  #
  #     config :room_sanctum, RoomSanctumWeb.Endpoint, server: true
  #
  # Then you can assemble a release by calling `mix release`.
  # See `mix help release` for more information.

  # ## Configuring the mailer
  #
  # In production you need to configure the mailer to use a different adapter.
  # Also, you may need to configure the Swoosh API client of your choice if you
  # are not using SMTP. Here is an example of the configuration:
  #
  #     config :room_sanctum, RoomSanctum.Mailer,
  #       adapter: Swoosh.Adapters.Mailgun,
  #       api_key: System.get_env("MAILGUN_API_KEY"),
  #       domain: System.get_env("MAILGUN_DOMAIN")
  #
  # For this example you need include a HTTP client required by Swoosh API client.
  # Swoosh supports Hackney and Finch out of the box:
  #
  #     config :swoosh, :api_client, Swoosh.ApiClient.Hackney
  #
  # See https://hexdocs.pm/swoosh/Swoosh.html#module-installation for details.
  # Error reporting to Vigil (config.exs). On when SENTRY_DSN is set, off when
  # it is unset or blank (an empty `sentry_dsn` in the Secret). The
  # source-context options are in prod.exs, where `mix
  # sentry.package_source_code` can read them at build time.
  case System.get_env("SENTRY_DSN", "") |> String.trim() do
    "" ->
      :ok

    dsn ->
      config :sentry,
        dsn: dsn,
        environment_name: System.get_env("SENTRY_ENVIRONMENT", "production"),
        release: "apollos_crib@" <> to_string(Application.spec(:room_sanctum, :vsn) || "dev"),
        tags: %{
          env: "production"
        },
        # Oban catches what a job raises, so a failing job never reaches the
        # logger handler as a crash. Reported on its last attempt only: a feed
        # that is down for one retry is not news, one that has used them all
        # is. Here rather than prod.exs because a release cannot carry a
        # function in its compiled config; merged into config.exs's
        # capture_errors and cron.
        integrations: [
          oban: [
            should_report_error_callback: fn _worker, job ->
              job.attempt >= job.max_attempts
            end
          ]
        ]
  end

  else

end

config :room_sanctum,
       env: config_env(),
       host: System.get_env("PHX_HOST", "localhost")

# Tile server for the Leaflet basemaps. Read here rather than in config.exs so
# a release is repointed at another server by restarting it. Every key is
# optional: with none set the frontend falls back to CARTO. See
# `RoomSanctum.Basemap` for what each one does.
config :room_sanctum, :basemap,
       url: System.get_env("TILE_URL"),
       dark_url: System.get_env("TILE_URL_DARK"),
       labels_url: System.get_env("TILE_LABELS_URL"),
       dark_labels_url: System.get_env("TILE_LABELS_URL_DARK"),
       attribution: System.get_env("TILE_ATTRIBUTION"),
       subdomains: System.get_env("TILE_SUBDOMAINS"),
       max_zoom: System.get_env("TILE_MAX_ZOOM")

# Scribus resolutions are the variants of the browser-ctl Mutation, read
# and changed through the mutant operator's HTTP API.
config :room_sanctum, RoomSanctum.Mutants,
  url: System.get_env("MUTANT_API_URL"),
  token: System.get_env("MUTANT_API_TOKEN"),
  namespace: System.get_env("MUTANT_NAMESPACE", "apollos-crib"),
  mutation: System.get_env("MUTANT_MUTATION", "browser-snap")

# Users who may start and stop Scribus resolutions.
config :room_sanctum,
  admin_emails:
    System.get_env("CRIB_ADMIN_EMAILS", "")
    |> String.split(",", trim: true)
    |> Enum.map(&String.trim/1)
