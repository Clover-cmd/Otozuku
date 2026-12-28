-- Otozuku Library — Supabase schema (BELUM LIVE)
-- Jalankan sekali di SQL Editor proyek Supabase milik pemilik proyek.
-- Kredit: Fikri · TikTok @gtfelaina · GitHub Clover-cmd · GPL-3.0
-- Tidak ada kredensial di file ini. Jangan taruh service-role key di aplikasi.

create extension if not exists pgcrypto;

-- ---------------------------------------------------------------- profiles
create table if not exists public.profiles (
  id uuid primary key references auth.users (id) on delete cascade,
  username text not null unique
    check (username ~ '^[a-z][a-z0-9_]{2,31}$'),
  display_name text not null check (char_length(display_name) between 1 and 80),
  avatar_path text,
  bio text check (bio is null or char_length(bio) <= 500),
  github_username text check (github_username is null or char_length(github_username) <= 39),
  tiktok_username text check (tiktok_username is null or char_length(tiktok_username) <= 32),
  role text not null default 'user'
    check (role in ('user', 'developer', 'moderator', 'admin')),
  is_verified boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.plugin_categories (
  id text primary key check (id ~ '^[a-z][a-z0-9-]{1,47}$'),
  name_id text not null,
  name_en text not null,
  sort_order int not null default 0
);

insert into public.plugin_categories (id, name_id, name_en, sort_order) values
  ('battery', 'Baterai', 'Battery', 10),
  ('network', 'Jaringan', 'Network', 20),
  ('display', 'Tampilan', 'Display', 30),
  ('apps', 'Aplikasi', 'Apps', 40),
  ('developer', 'Developer', 'Developer', 50),
  ('personalization', 'Personalisasi', 'Personalization', 60),
  ('automation', 'Otomasi', 'Automation', 70),
  ('tools', 'Alat', 'Tools', 80)
on conflict (id) do nothing;

-- ---------------------------------------------------------------- plugins
create table if not exists public.plugins (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references public.profiles (id) on delete cascade,
  slug text not null unique check (slug ~ '^[a-z][a-z0-9_-]{1,63}$'),
  name text not null check (char_length(name) between 1 and 100),
  summary text not null check (char_length(summary) between 1 and 280),
  description text not null check (char_length(description) between 1 and 10000),
  category_id text references public.plugin_categories (id),
  license text not null default 'GPL-3.0' check (char_length(license) <= 64),
  icon_path text,
  banner_path text,
  homepage_url text check (homepage_url is null or homepage_url like 'https://%'),
  repository_url text check (repository_url is null or repository_url like 'https://%'),
  permissions text[] not null default '{}'
    check (permissions <@ array['SHELL','APPS','FILES','NETWORK','NOTIFICATIONS','SETTINGS','AUTOMATION']::text[]),
  min_otozuku_version_code int not null default 4 check (min_otozuku_version_code >= 1),
  status text not null default 'draft'
    check (status in ('draft', 'pending', 'approved', 'rejected', 'suspended')),
  download_count bigint not null default 0 check (download_count >= 0),
  rating_avg numeric(3,2) not null default 0 check (rating_avg between 0 and 5),
  rating_count int not null default 0 check (rating_count >= 0),
  published_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists plugins_status_idx on public.plugins (status, published_at desc);
create index if not exists plugins_owner_idx on public.plugins (owner_id);
create index if not exists plugins_category_idx on public.plugins (category_id) where status = 'approved';

create table if not exists public.plugin_versions (
  id uuid primary key default gen_random_uuid(),
  plugin_id uuid not null references public.plugins (id) on delete cascade,
  version text not null check (version ~ '^[0-9]+(\.[0-9]+){0,3}([.-][A-Za-z0-9.-]+)?$'),
  version_code int not null check (version_code between 1 and 1000000),
  package_path text not null,
  sha256 text not null check (sha256 ~ '^[a-f0-9]{64}$'),
  size_bytes bigint not null check (size_bytes between 1 and 20971520),
  changelog text check (changelog is null or char_length(changelog) <= 4000),
  status text not null default 'pending'
    check (status in ('pending', 'approved', 'rejected', 'yanked')),
  created_at timestamptz not null default now(),
  unique (plugin_id, version_code)
);
create index if not exists plugin_versions_plugin_idx
  on public.plugin_versions (plugin_id, version_code desc);

-- ---------------------------------------------------------------- releases
create table if not exists public.releases (
  id uuid primary key default gen_random_uuid(),
  version text not null unique check (version ~ '^[0-9]+(\.[0-9]+){0,3}([.-][A-Za-z0-9.-]+)?$'),
  version_code int not null unique check (version_code >= 1),
  title text not null check (char_length(title) between 1 and 160),
  notes text not null check (char_length(notes) between 1 and 20000),
  artifact_path text,
  download_url text check (download_url is null or download_url like 'https://%'),
  sha256 text check (sha256 is null or sha256 ~ '^[a-f0-9]{64}$'),
  size_bytes bigint check (size_bytes is null or size_bytes > 0),
  min_android int not null default 11 check (min_android >= 11),
  status text not null default 'draft' check (status in ('draft', 'published', 'yanked')),
  published_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (artifact_path is not null or download_url is not null)
);

-- ---------------------------------------------------------------- community
create table if not exists public.posts (
  id uuid primary key default gen_random_uuid(),
  author_id uuid not null references public.profiles (id) on delete cascade,
  title text not null check (char_length(title) between 1 and 160),
  body text not null check (char_length(body) between 1 and 20000),
  image_path text,
  status text not null default 'draft'
    check (status in ('draft', 'published', 'removed')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists posts_status_idx on public.posts (status, created_at desc);

create table if not exists public.comments (
  id uuid primary key default gen_random_uuid(),
  author_id uuid not null references public.profiles (id) on delete cascade,
  plugin_id uuid references public.plugins (id) on delete cascade,
  post_id uuid references public.posts (id) on delete cascade,
  body text not null check (char_length(body) between 1 and 4000),
  status text not null default 'visible' check (status in ('visible', 'removed')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check ((plugin_id is not null) <> (post_id is not null))
);
create index if not exists comments_plugin_idx on public.comments (plugin_id, created_at desc);
create index if not exists comments_post_idx on public.comments (post_id, created_at desc);

create table if not exists public.ratings (
  plugin_id uuid not null references public.plugins (id) on delete cascade,
  user_id uuid not null references public.profiles (id) on delete cascade,
  score int not null check (score between 1 and 5),
  review text check (review is null or char_length(review) <= 2000),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  primary key (plugin_id, user_id)
);

create table if not exists public.reports (
  id uuid primary key default gen_random_uuid(),
  reporter_id uuid not null references public.profiles (id) on delete cascade,
  plugin_id uuid references public.plugins (id) on delete cascade,
  post_id uuid references public.posts (id) on delete cascade,
  comment_id uuid references public.comments (id) on delete cascade,
  reason text not null check (char_length(reason) between 1 and 2000),
  status text not null default 'open' check (status in ('open', 'reviewed', 'dismissed', 'actioned')),
  created_at timestamptz not null default now(),
  check (num_nonnulls(plugin_id, post_id, comment_id) = 1)
);

-- ---------------------------------------------------------------- functions
create or replace function public.set_updated_at()
returns trigger language plpgsql as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

create or replace function public.is_moderator()
returns boolean
language sql stable security definer set search_path = public
as $$
  select exists (
    select 1 from public.profiles
    where id = auth.uid() and role in ('moderator', 'admin')
  );
$$;

create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = public as $$
declare
  base_username text;
begin
  base_username := lower(regexp_replace(
    coalesce(new.raw_user_meta_data ->> 'username', split_part(new.email, '@', 1), 'user'),
    '[^a-z0-9_]', '_', 'g'));
  if base_username !~ '^[a-z]' then base_username := 'u_' || base_username; end if;
  base_username := left(base_username, 24);
  insert into public.profiles (id, username, display_name)
  values (
    new.id,
    base_username || '_' || left(replace(new.id::text, '-', ''), 6),
    coalesce(new.raw_user_meta_data ->> 'display_name', split_part(new.email, '@', 1), 'Pengguna Otozuku')
  )
  on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

create or replace function public.guard_profile_privileges()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if not public.is_moderator() then
    new.role := old.role;
    new.is_verified := old.is_verified;
  end if;
  return new;
end;
$$;

create or replace function public.guard_plugin_status()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if not public.is_moderator() and new.status is distinct from old.status then
    -- Pemilik hanya boleh draft -> pending (ajukan review) atau kembali ke draft.
    if not (old.status in ('draft', 'rejected') and new.status in ('pending', 'draft')) then
      raise exception 'Perubahan status plugin memerlukan moderator';
    end if;
  end if;
  if new.status = 'approved' and new.published_at is null then
    new.published_at := now();
  end if;
  return new;
end;
$$;

create or replace function public.refresh_plugin_rating()
returns trigger language plpgsql security definer set search_path = public as $$
declare
  target uuid := coalesce(new.plugin_id, old.plugin_id);
begin
  update public.plugins p set
    rating_count = (select count(*) from public.ratings r where r.plugin_id = target),
    rating_avg = coalesce((select round(avg(score)::numeric, 2)
                            from public.ratings r where r.plugin_id = target), 0)
  where p.id = target;
  return coalesce(new, old);
end;
$$;

do $$
declare t text;
begin
  foreach t in array array['profiles','plugins','releases','posts','comments','ratings']
  loop
    execute format('drop trigger if exists set_updated_at on public.%I', t);
    execute format(
      'create trigger set_updated_at before update on public.%I
       for each row execute function public.set_updated_at()', t);
  end loop;
end;
$$;

drop trigger if exists guard_profile_privileges on public.profiles;
create trigger guard_profile_privileges
  before update on public.profiles
  for each row execute function public.guard_profile_privileges();

drop trigger if exists guard_plugin_status on public.plugins;
create trigger guard_plugin_status
  before update on public.plugins
  for each row execute function public.guard_plugin_status();

drop trigger if exists refresh_plugin_rating on public.ratings;
create trigger refresh_plugin_rating
  after insert or update or delete on public.ratings
  for each row execute function public.refresh_plugin_rating();

-- ---------------------------------------------------------------- RLS
alter table public.profiles enable row level security;
alter table public.plugin_categories enable row level security;
alter table public.plugins enable row level security;
alter table public.plugin_versions enable row level security;
alter table public.releases enable row level security;
alter table public.posts enable row level security;
alter table public.comments enable row level security;
alter table public.ratings enable row level security;
alter table public.reports enable row level security;

create policy "profiles public read" on public.profiles
  for select using (true);
create policy "profiles update own" on public.profiles
  for update using (auth.uid() = id) with check (auth.uid() = id);
create policy "profiles moderator update" on public.profiles
  for update using (public.is_moderator()) with check (public.is_moderator());

create policy "categories public read" on public.plugin_categories
  for select using (true);
create policy "categories moderator write" on public.plugin_categories
  for all using (public.is_moderator()) with check (public.is_moderator());

create policy "plugins public read approved" on public.plugins
  for select using (status = 'approved' or owner_id = auth.uid() or public.is_moderator());
create policy "plugins insert own" on public.plugins
  for insert with check (owner_id = auth.uid() and status in ('draft', 'pending'));
create policy "plugins update own" on public.plugins
  for update using (owner_id = auth.uid()) with check (owner_id = auth.uid());
create policy "plugins moderator update" on public.plugins
  for update using (public.is_moderator()) with check (public.is_moderator());
create policy "plugins delete own draft" on public.plugins
  for delete using ((owner_id = auth.uid() and status in ('draft', 'rejected')) or public.is_moderator());

create policy "plugin versions read approved" on public.plugin_versions
  for select using (
    public.is_moderator()
    or exists (select 1 from public.plugins p
               where p.id = plugin_id and (p.owner_id = auth.uid()
                 or (p.status = 'approved' and plugin_versions.status = 'approved')))
  );
create policy "plugin versions insert own" on public.plugin_versions
  for insert with check (
    status = 'pending'
    and exists (select 1 from public.plugins p
                where p.id = plugin_id and p.owner_id = auth.uid())
  );
create policy "plugin versions moderator update" on public.plugin_versions
  for update using (public.is_moderator()) with check (public.is_moderator());

create policy "releases public read published" on public.releases
  for select using (status = 'published' or public.is_moderator());
create policy "releases moderator write" on public.releases
  for all using (public.is_moderator()) with check (public.is_moderator());

create policy "posts public read published" on public.posts
  for select using (status = 'published' or author_id = auth.uid() or public.is_moderator());
create policy "posts insert own" on public.posts
  for insert with check (author_id = auth.uid() and status in ('draft', 'published'));
create policy "posts update own" on public.posts
  for update using (author_id = auth.uid()) with check (author_id = auth.uid());
create policy "posts moderator update" on public.posts
  for update using (public.is_moderator()) with check (public.is_moderator());
create policy "posts delete own" on public.posts
  for delete using (author_id = auth.uid() or public.is_moderator());

create policy "comments public read visible" on public.comments
  for select using (status = 'visible' or author_id = auth.uid() or public.is_moderator());
create policy "comments insert own" on public.comments
  for insert with check (
    author_id = auth.uid() and status = 'visible'
    and (plugin_id is null or exists (
      select 1 from public.plugins p where p.id = plugin_id and p.status = 'approved'))
    and (post_id is null or exists (
      select 1 from public.posts p where p.id = post_id and p.status = 'published'))
  );
create policy "comments update own" on public.comments
  for update using (author_id = auth.uid()) with check (author_id = auth.uid());
create policy "comments moderator update" on public.comments
  for update using (public.is_moderator()) with check (public.is_moderator());
create policy "comments delete own" on public.comments
  for delete using (author_id = auth.uid() or public.is_moderator());

create policy "ratings public read" on public.ratings
  for select using (true);
create policy "ratings insert own approved plugin" on public.ratings
  for insert with check (
    user_id = auth.uid()
    and exists (select 1 from public.plugins p
                where p.id = plugin_id and p.status = 'approved')
  );
create policy "ratings update own" on public.ratings
  for update using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "ratings delete own" on public.ratings
  for delete using (user_id = auth.uid() or public.is_moderator());

create policy "reports insert own" on public.reports
  for insert with check (reporter_id = auth.uid());
create policy "reports read own or moderator" on public.reports
  for select using (reporter_id = auth.uid() or public.is_moderator());
create policy "reports moderator update" on public.reports
  for update using (public.is_moderator()) with check (public.is_moderator());

-- ---------------------------------------------------------------- storage
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values
  ('avatars', 'avatars', true, 2097152, array['image/png','image/jpeg','image/webp']),
  ('plugin-icons', 'plugin-icons', true, 1048576, array['image/png','image/jpeg','image/webp','image/svg+xml']),
  ('plugin-banners', 'plugin-banners', true, 5242880, array['image/png','image/jpeg','image/webp','image/svg+xml']),
  ('post-media', 'post-media', true, 10485760, array['image/png','image/jpeg','image/webp']),
  ('plugin-packages', 'plugin-packages', false, 20971520, array['application/zip','application/octet-stream']),
  ('release-artifacts', 'release-artifacts', false, 209715200, array['application/vnd.android.package-archive','application/octet-stream'])
on conflict (id) do nothing;

-- Folder pertama setiap objek wajib auth.uid() pemilik.
create policy "public buckets read" on storage.objects
  for select using (bucket_id in ('avatars','plugin-icons','plugin-banners','post-media'));
create policy "own folder insert" on storage.objects
  for insert with check (
    auth.uid() is not null
    and (storage.foldername(name))[1] = auth.uid()::text
    and (bucket_id <> 'release-artifacts' or public.is_moderator())
  );
create policy "own folder update" on storage.objects
  for update using ((storage.foldername(name))[1] = auth.uid()::text or public.is_moderator())
  with check ((storage.foldername(name))[1] = auth.uid()::text or public.is_moderator());
create policy "own folder delete" on storage.objects
  for delete using ((storage.foldername(name))[1] = auth.uid()::text or public.is_moderator());
create policy "private packages owner or moderator read" on storage.objects
  for select using (
    bucket_id in ('plugin-packages','release-artifacts')
    and ((storage.foldername(name))[1] = auth.uid()::text or public.is_moderator())
  );
-- Unduhan publik paket plugin approved: Edge Function memverifikasi status
-- plugin lalu menerbitkan signed URL berumur pendek dengan service role
-- di sisi server. Jangan buat bucket plugin-packages menjadi publik.

-- Penjaga moderasi: pemilik tidak dapat menghidupkan lagi konten yang
-- dihapus moderator, dan tidak dapat memindahkan komentar antar target.
create or replace function public.guard_post_status()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if not public.is_moderator() and old.status = 'removed' and new.status <> 'removed' then
    raise exception 'Posting yang dihapus moderator tidak dapat diterbitkan ulang';
  end if;
  return new;
end;
$$;

create or replace function public.guard_comment_status()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if not public.is_moderator() then
    if old.status = 'removed' and new.status <> 'removed' then
      raise exception 'Komentar yang dihapus moderator tidak dapat ditampilkan ulang';
    end if;
    new.plugin_id := old.plugin_id;
    new.post_id := old.post_id;
    new.author_id := old.author_id;
  end if;
  return new;
end;
$$;

drop trigger if exists guard_post_status on public.posts;
create trigger guard_post_status
  before update on public.posts
  for each row execute function public.guard_post_status();

drop trigger if exists guard_comment_status on public.comments;
create trigger guard_comment_status
  before update on public.comments
  for each row execute function public.guard_comment_status();
