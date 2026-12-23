defmodule RoomSanctumWeb.Api.IntroducerApiTest do
  @moduledoc """
  What the Android introducer asks of the server: signing in, its Ankyra,
  signing out. Each test has its own client IP, so the shared rate limiter's
  counters don't leak between them.
  """
  use RoomSanctumWeb.ConnCase, async: false
  use RoomSanctumWeb, :verified_routes

  alias NeiamAuth.AppCode
  alias RoomSanctum.{Accounts, OwnershipFixtures, Repo}
  alias RoomSanctum.Accounts.UserToken

  @password "hello world!hello world!"

  setup %{conn: conn} do
    # users_rabbit comes from the hermes repo's migrations, which the sanctum
    # test database doesn't have. DDL is transactional in Postgres, so this
    # goes with the sandbox's rollback.
    Repo.query!("""
    CREATE TABLE IF NOT EXISTS users_rabbit (
      id bigserial PRIMARY KEY, username uuid, password varchar, topic varchar,
      client_ids varchar[] DEFAULT '{}', auto_register_clients boolean DEFAULT true,
      user_id bigint, inserted_at timestamp NOT NULL, updated_at timestamp NOT NULL)
    """)

    n = System.unique_integer([:positive])
    ip = {10, rem(div(n, 65_536), 256), rem(div(n, 256), 256), rem(n, 256)}
    {:ok, conn: %{conn | remote_ip: ip}, user: OwnershipFixtures.owner()}
  end

  defp ankyra_for(user, topic) do
    {:ok, ankyra} =
      Accounts.create_rabbit_user(%{
        username: Ecto.UUID.generate(),
        password: "hunter2",
        topic: topic,
        user_id: user.id
      })

    ankyra
  end

  defp token_for(user) do
    {:ok, %{token: token}} = Accounts.issue_app_token(user, "Pixel", :password)
    token
  end

  defp as(conn, token), do: put_req_header(conn, "authorization", "Bearer " <> token)

  defp sign_in(conn, email, password) do
    post(conn, ~p"/api/v1/auth/password", %{
      username_or_email: email,
      password: password,
      device_name: "Pixel"
    })
  end

  test "methods: password, and nothing the introducer has no way to use", %{conn: conn} do
    body = json_response(get(conn, ~p"/api/v1/auth/methods"), 200)

    assert %{"password" => true, "scan" => false, "magic_link" => false} = body
    assert %{"enabled" => false} = body["oidc"]
  end

  test "a password sign-in's token lists the Ankyra", %{conn: conn, user: user} do
    ankyra = ankyra_for(user, "Front Door & Back")
    signed_in = sign_in(conn, user.email, @password)

    assert ["no-store"] = get_resp_header(signed_in, "cache-control")
    assert %{"token" => token, "user" => %{"email" => email}} = json_response(signed_in, 200)
    assert email == user.email

    listed = conn |> as(token) |> get(~p"/api/v1/ankyra")
    assert ["no-store"] = get_resp_header(listed, "cache-control")
    assert %{"ankyra" => [only]} = json_response(listed, 200)
    assert %{"topic" => "Front Door & Back", "auto_register" => true} = only

    link = URI.parse(only["pairing_uri"])
    params = URI.decode_query(link.query)
    assert {link.scheme, link.host} == {"apolloscrib", "ankyra"}
    assert params["user"] == ankyra.username
    assert params["pass"] == "hunter2"
    assert params["topic"] == "Front Door & Back"
  end

  test "a wrong password and an unknown address get the same answer", %{conn: conn, user: user} do
    wrong = json_response(sign_in(conn, user.email, "not the password"), 401)
    unknown = json_response(sign_in(conn, "nobody@example.com", "not the password"), 401)

    assert wrong == unknown
    assert wrong["error"] == "invalid_credentials"
  end

  test "guesses at one account run out", %{conn: conn, user: user} do
    for _ <- 1..5, do: sign_in(conn, user.email, "not the password")
    assert %{"error" => "rate_limited"} = json_response(sign_in(conn, user.email, @password), 429)
  end

  test "someone else's Ankyra are not listed", %{conn: conn, user: user} do
    ankyra_for(OwnershipFixtures.owner(), "Theirs")

    assert %{"ankyra" => []} =
             conn |> as(token_for(user)) |> get(~p"/api/v1/ankyra") |> json_response(200)
  end

  test "no token, a bad one, a session's or an expired one is a 401", %{conn: conn, user: user} do
    session = Base.url_encode64(Accounts.generate_user_session_token(user), padding: false)
    expired = token_for(user)
    long_ago = NaiveDateTime.add(NaiveDateTime.utc_now(:second), -61 * 24 * 3600)

    {:ok, query} = UserToken.api_token_query(expired)
    Repo.update_all(query, set: [inserted_at: long_ago])

    assert conn |> get(~p"/api/v1/ankyra") |> json_response(401)

    for token <- ["", "not base64!", session, expired] do
      assert conn |> as(token) |> get(~p"/api/v1/ankyra") |> json_response(401)
    end
  end

  test "signing out ends that token and no other", %{conn: conn, user: user} do
    {gone, kept} = {token_for(user), token_for(user)}

    assert conn |> as(gone) |> delete(~p"/api/v1/sessions/current") |> response(204)
    assert conn |> as(gone) |> get(~p"/api/v1/ankyra") |> json_response(401)
    assert conn |> as(kept) |> get(~p"/api/v1/ankyra") |> json_response(200)
  end

  test "an SSO code is spent once, with its verifier", %{conn: conn, user: user} do
    verifier = String.duplicate("v", 43)
    {:ok, code} = AppCode.create(user.id, NeiamAuth.App.s256(verifier), "Pixel")
    exchange = %{code: code, code_verifier: verifier}

    assert %{"token" => token} =
             conn |> post(~p"/api/v1/auth/oidc/exchange", exchange) |> json_response(200)

    assert conn |> as(token) |> get(~p"/api/v1/ankyra") |> json_response(200)

    assert %{"error" => "invalid_grant"} =
             conn |> post(~p"/api/v1/auth/oidc/exchange", exchange) |> json_response(400)
  end
end
