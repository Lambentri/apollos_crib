defmodule RoomSanctumWeb.ApiAuth do
  @moduledoc """
  `Authorization: Bearer <token>` for `/api/v1`: assigns `:current_user` and
  `:api_token`, or answers 401 in the shared error shape.
  """

  import Plug.Conn

  alias RoomSanctum.Accounts

  def init(opts), do: opts

  def call(conn, _opts) do
    with ["Bearer " <> token] <- get_req_header(conn, "authorization"),
         %Accounts.User{} = user <- Accounts.get_user_by_api_token(token) do
      conn |> assign(:current_user, user) |> assign(:api_token, token)
    else
      _ -> NeiamAuth.App.json_error(conn, 401, :unauthenticated, "Sign in again.")
    end
  end
end
