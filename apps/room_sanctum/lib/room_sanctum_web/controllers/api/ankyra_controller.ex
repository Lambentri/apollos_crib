defmodule RoomSanctumWeb.Api.AnkyraController do
  @moduledoc """
  `GET /api/v1/ankyra`: the signed-in user's Ankyra, each with the pairing
  link its page draws as a QR. The link carries the Ankyra's credentials, so
  only its owner gets it and nothing may cache it.
  """

  use RoomSanctumWeb, :controller

  import NeiamAuth.App, only: [put_no_store: 2]

  alias RoomSanctum.Accounts
  alias RoomSanctumWeb.AnkyraPairing

  plug :put_no_store

  def index(conn, _params) do
    broker = AnkyraPairing.default_broker()

    ankyra =
      {:user, conn.assigns.current_user.id}
      |> Accounts.list_users_rabbit()
      |> Enum.sort_by(&{&1.topic, &1.id})
      |> Enum.map(fn a ->
        %{
          id: a.id,
          topic: a.topic,
          auto_register: a.auto_register_clients,
          pairing_uri: AnkyraPairing.uri(a, broker)
        }
      end)

    json(conn, %{ankyra: ankyra})
  end
end
