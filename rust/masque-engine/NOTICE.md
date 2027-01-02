# Attribution

Gora's experimental Rust MASQUE engine (in `rust/masque-engine/`) is
modelled on the design of the Usque project's Rust engine.

- Upstream project: Usque — <https://github.com/GeorgeXie2333/usque-app>
- Upstream license: MIT License
- Upstream copyright: Copyright (c) 2025 Diniboy1123, Copyright (c) 2026 GeorgeXie2333

The upstream MIT license text:

> Permission is hereby granted, free of charge, to any person obtaining a
> copy of this software and associated documentation files (the "Software"),
> to deal in the Software without restriction, including without limitation
> the rights to use, copy, modify, merge, publish, distribute, sublicense,
> and/or sell copies of the Software, and to permit persons to whom the
> Software is furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included
> in all copies or substantial portions of the Software.

Step 1 of Gora's MASQUE work copies no Usque source code: only the
architecture and the JNI API shape (function names and parameter layout)
were used as a reference. If Usque code is reused in a later step, this
notice will be updated to list the exact files and their origin.

Step 3 of Gora's MASQUE work also uses Usque as a design reference, and
again copies no Usque source code. The enrollment flow (PATCH
`{apiRoot}/v0a4471/reg/{device_id}`, `key_type: secp256r1`,
`tunnel_type: masque`, endpoint pin from `config.peers[0].public_key`)
was verified against Usque `crates/usque-core/src/registration.rs`
(`RegistrationClient::enroll`) and `identity.rs` (`MasqueKeyPair`), and
the self-signed client-certificate idea against Usque
`crates/usque-transport/src/h2.rs` (`self_signed_certificate`). Gora's
implementation (`MasqueIdentityManager.kt`,
`WarpApiClient.enrollMasqueIdentity`) is Gora's own code, written from
that verified protocol description.
