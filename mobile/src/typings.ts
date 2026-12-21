export type RemoveLeadingSlash<S extends string> = S extends `/${infer Rest}` ? Rest : S

export type RemoveLeadingSlashFromUnion<T extends string> = T extends any ? RemoveLeadingSlash<T> : never
