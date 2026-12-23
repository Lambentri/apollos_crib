defmodule RoomSanctumWeb.AnkyraPairing do
  @moduledoc """
  An Ankyra's connection as a link, for the QR on its own page and for the
  Android introducer (`RoomSanctumWeb.Api.AnkyraController`).
  """

  @doc """
  Everything a client needs to subscribe, as one link.

  A custom scheme rather than a payload the app has to be pointed at: the
  phone's own camera resolves it, so pairing is scan-and-open with no scanner
  in the client and no five fields retyped by hand.
  """
  def uri(ankyra, broker) do
    query =
      URI.encode_query(%{
        "host" => broker.host,
        "port" => broker.port,
        "user" => ankyra.username,
        "pass" => ankyra.password,
        "topic" => ankyra.topic,
        "tls" => if(broker.tls, do: "1", else: "0")
      })

    "apolloscrib://ankyra?" <> query
  end

  @doc "Where the broker probably is, for a client; the user can correct it."
  def default_broker do
    configured = Application.get_env(:room_sanctum, :mqtt, [])

    %{
      # The app's own hostname is the best guess available and is right
      # whenever the broker sits behind the same name.
      host: Keyword.get(configured, :host) || endpoint_host(),
      port: Keyword.get(configured, :port, 1883),
      tls: Keyword.get(configured, :tls, false)
    }
  end

  defp endpoint_host do
    RoomSanctumWeb.Endpoint.config(:url)[:host] || "localhost"
  end
end
