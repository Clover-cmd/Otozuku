-- WarnetKu Bridge cloud relay (Supabase). Run once in SQL Editor.
-- Bridge publishes read-only snapshots outbound over HTTPS with a per-bridge
-- secret; phones fetch with a per-device token. No SQL credentials stored.
create extension if not exists pgcrypto;

create table if not exists public.warnetku_relay_bridges (
  bridge_id text primary key,
  secret_hash text not null,
  snapshot jsonb,
  updated_at timestamptz not null default now()
);
create table if not exists public.warnetku_relay_devices (
  bridge_id text not null references public.warnetku_relay_bridges(bridge_id) on delete cascade,
  token_hash text not null,
  created_at timestamptz not null default now(),
  primary key (bridge_id, token_hash)
);
alter table public.warnetku_relay_bridges enable row level security;
alter table public.warnetku_relay_devices enable row level security;
-- No direct anon table access; only the security-definer RPCs below.

create or replace function public.warnetku_relay_publish(p_bridge_id text, p_secret text, p_snapshot jsonb)
returns void language plpgsql security definer set search_path = public as $$
declare v_hash text := encode(digest(p_secret, 'sha256'), 'hex');
begin
  insert into public.warnetku_relay_bridges(bridge_id, secret_hash, snapshot, updated_at)
  values (p_bridge_id, v_hash, p_snapshot, now())
  on conflict (bridge_id) do update
    set snapshot = excluded.snapshot, updated_at = now()
    where public.warnetku_relay_bridges.secret_hash = v_hash;
  if not found then raise exception 'relay secret ditolak'; end if;
end $$;

create or replace function public.warnetku_relay_register_device(p_bridge_id text, p_secret text, p_token_hash text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.warnetku_relay_bridges
                 where bridge_id = p_bridge_id
                   and secret_hash = encode(digest(p_secret, 'sha256'), 'hex')) then
    raise exception 'relay secret ditolak';
  end if;
  insert into public.warnetku_relay_devices(bridge_id, token_hash)
  values (p_bridge_id, p_token_hash) on conflict do nothing;
end $$;

create or replace function public.warnetku_relay_revoke_devices(p_bridge_id text, p_secret text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.warnetku_relay_bridges
                 where bridge_id = p_bridge_id
                   and secret_hash = encode(digest(p_secret, 'sha256'), 'hex')) then
    raise exception 'relay secret ditolak';
  end if;
  delete from public.warnetku_relay_devices where bridge_id = p_bridge_id;
end $$;

create or replace function public.warnetku_relay_fetch(p_bridge_id text, p_token text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare v_snapshot jsonb; v_updated timestamptz;
begin
  if not exists (select 1 from public.warnetku_relay_devices
                 where bridge_id = p_bridge_id
                   and token_hash = encode(digest(p_token, 'sha256'), 'hex')) then
    raise exception 'token device ditolak';
  end if;
  select snapshot, updated_at into v_snapshot, v_updated
  from public.warnetku_relay_bridges where bridge_id = p_bridge_id;
  if v_snapshot is null then raise exception 'bridge offline'; end if;
  return jsonb_build_object('snapshot', v_snapshot, 'updatedAt', v_updated);
end $$;

revoke all on function public.warnetku_relay_publish(text,text,jsonb) from public;
revoke all on function public.warnetku_relay_register_device(text,text,text) from public;
revoke all on function public.warnetku_relay_revoke_devices(text,text) from public;
revoke all on function public.warnetku_relay_fetch(text,text) from public;
grant execute on function public.warnetku_relay_publish(text,text,jsonb) to anon;
grant execute on function public.warnetku_relay_register_device(text,text,text) to anon;
grant execute on function public.warnetku_relay_revoke_devices(text,text) to anon;
grant execute on function public.warnetku_relay_fetch(text,text) to anon;
