defmodule RoomSanctumWeb.Api.AuthController do
  @moduledoc """
  Signing the Android introducer in. The shapes are neiam_auth's, shared with
  every NEIAM app:

      GET    /api/v1/auth/methods
      POST   /api/v1/auth/password       {username_or_email, password, device_name}
      POST   /api/v1/auth/oidc/exchange  (NeiamAuth.App.ExchangePlug)
      DELETE /api/v1/sessions/current    (bearer)

  The password path makes the web log-in's checks, with its functions.
  """

  use RoomSanctumWeb, :controller

  import NeiamAuth.App, only: [put_no_store: 2]

  alias NeiamAuth.App
  alias RoomSanctum.Accounts

  plug :put_no_store

  def methods(conn, _params) do
    json(
      conn,
      App.methods(
        app_name: "Apollo's Crib",
        server: RoomSanctumWeb.Endpoint.url(),
        # Nothing on the web draws a sign-in QR, and there are no email links.
        scan: false,
        magic_link: false
      )
    )
  end

  def password(conn, %{"username_or_email" => email, "password" => password} = params)
      when is_binary(email) and email != "" and is_binary(password) and password != "" do
    with true <- NeiamAuth.local_login_enabled?(),
         :ok <- App.rate_limit(conn, :password, email) do
      App.with_floor(fn -> check_password(conn, email, password, params["device_name"]) end)
    else
      false ->
        App.json_error(
          conn,
          403,
          :password_login_off,
          "This server only allows single sign-on."
        )

      {:error, retry_after} ->
        App.rate_limited(conn, retry_after)
    end
  end

  def password(conn, _params) do
    App.json_error(conn, 400, :bad_request, "username_or_email and password are required.")
  end

  def sign_out(conn, _params) do
    Accounts.delete_api_token(conn.assigns.api_token)
    send_resp(conn, 204, "")
  end

  defp check_password(conn, email, password, device_name) do
    user = Accounts.get_user_by_email_and_password(String.trim(email), password)

    cond do
      is_nil(user) ->
        App.json_error(conn, 401, :invalid_credentials, "Invalid email or password.")

      # Only after the password checked out, as on the web.
      not NeiamAuth.password_login_allowed?(user) ->
        App.json_error(conn, 403, :refused, "This account signs in with NEIAM.")

      true ->
        {:ok, body} = Accounts.issue_app_token(user, App.device_name(device_name), :password)
        json(conn, body)
    end
  end
end
