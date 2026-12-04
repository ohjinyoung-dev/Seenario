-- 개인화 메모리 + 벡터 검색 (2026-12-04)
-- Supabase 대시보드 SQL 편집기에서 한 번 실행한다. 여러 번 실행해도 안전하게 썼다.
-- - memories.kind: visit(묘사할 때 자동 저장하는 방문 기록) / story(대화에서 들은 경험·감정·취향)
-- - memories.embedding: Gemini 임베딩 768차원. 기억 글(description)의 의미 좌표
-- - user_profile: AI가 고쳐 쓰는 "이 사용자에 대한 메모" 한 줄 요약
-- - match_memories(): 내 기억 중 의미가 가까운 순서로 찾기 (RLS 그대로, 사용자 토큰으로 호출)
-- 사진은 저장하지 않는다. 글만 저장한다.

create extension if not exists vector with schema extensions;

-- ---------------------------------------------------------------------------
-- memories: 종류와 임베딩
-- ---------------------------------------------------------------------------
alter table public.memories
    add column if not exists kind text not null default 'story';

alter table public.memories drop constraint if exists memories_kind_check;
alter table public.memories add constraint memories_kind_check
    check (kind in ('visit', 'story'));

alter table public.memories
    add column if not exists embedding extensions.vector(768);

-- 행이 많아지면(수천 개 이상) 아래 인덱스를 만든다. 지금은 사용자별 행이 적어 필요 없다.
-- create index if not exists memories_embedding_idx
--     on public.memories using hnsw (embedding extensions.vector_cosine_ops);

-- ---------------------------------------------------------------------------
-- user_profile
-- ---------------------------------------------------------------------------
create table if not exists public.user_profile (
    user_id    uuid primary key default auth.uid() references auth.users (id) on delete cascade,
    summary    text not null default '' check (char_length(summary) <= 1000),
    updated_at timestamptz not null default now()
);

-- 실제 DB에는 schema.sql의 set_updated_at()이 없을 수 있어서 여기서 만든다(있으면 같은 내용으로 덮어씀).
create or replace function public.set_updated_at()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    new.updated_at = now();
    return new;
end;
$$;

drop trigger if exists user_profile_set_updated_at on public.user_profile;
create trigger user_profile_set_updated_at
    before update on public.user_profile
    for each row execute function public.set_updated_at();

alter table public.user_profile enable row level security;

drop policy if exists "user_profile_select_own" on public.user_profile;
create policy "user_profile_select_own" on public.user_profile
    for select to authenticated using (auth.uid() = user_id);
drop policy if exists "user_profile_insert_own" on public.user_profile;
create policy "user_profile_insert_own" on public.user_profile
    for insert to authenticated with check (auth.uid() = user_id);
drop policy if exists "user_profile_update_own" on public.user_profile;
create policy "user_profile_update_own" on public.user_profile
    for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);

-- ---------------------------------------------------------------------------
-- match_memories: 내 기억 중 query와 의미가 가까운 순서로 match_count개
-- - similarity = 1 - 코사인 거리 (1에 가까울수록 비슷함)
-- - filter_kind: 'visit' / 'story' / null(전부)
-- - since: 이 시각 이후에 저장한 것만 (null이면 전부)
-- ---------------------------------------------------------------------------
create or replace function public.match_memories(
    query extensions.vector(768),
    match_count int default 3,
    min_similarity float default 0.75,
    filter_kind text default null,
    since timestamptz default null
) returns table (
    id uuid,
    kind text,
    description text,
    place_type text,
    mood text,
    created_at timestamptz,
    similarity float
)
language sql
stable
security invoker
set search_path = ''
as $$
    select m.id, m.kind, m.description, m.place_type, m.mood, m.created_at,
           1 - (m.embedding operator(extensions.<=>) query) as similarity
    from public.memories m
    where m.user_id = auth.uid()
      and m.embedding is not null
      and (filter_kind is null or m.kind = filter_kind)
      and (since is null or m.created_at >= since)
      and 1 - (m.embedding operator(extensions.<=>) query) >= min_similarity
    order by m.embedding operator(extensions.<=>) query
    limit least(greatest(match_count, 1), 10);
$$;

revoke execute on function public.match_memories(extensions.vector, int, float, text, timestamptz) from public, anon;
grant execute on function public.match_memories(extensions.vector, int, float, text, timestamptz) to authenticated;
