# Disclaimer and Terms of Use

**Version:** 1.2
**Effective date:** 22 December 2026
**Applies to:** Lumen (the "Software"), including the Android client source code and packages, the
Windows and Linux desktop client (single executable with its background worker mode), the bundled
engine binaries (`liblumenengine.so`, `warpscout`, `mihomo`), official builds, documentation and
examples in this repository.

> This document is the complete statement of the project regarding the nature of the Software,
> lawful use, exclusion of warranties, allocation of liability and risk warnings. The Disclaimer
> section shown inside the app is a summary only; where it differs from this document, this
> document prevails.
>
> This document is not legal advice for any specific situation or jurisdiction. You should consult
> a qualified lawyer about the legality of your own conduct.

---

## Quick summary (non-operative)

1. Lumen is **client software**. It is not a VPN service, not a proxy service, sells no nodes or
   subscriptions and operates no network-access business. Egress is provided by Cloudflare WARP,
   which this project does not control.
2. **Whether you may use it, and where, is your own decision and your own responsibility.** Some
   jurisdictions license, register or restrict cross-border network access and international
   gateway channels; establishing or using such channels without authorisation may be unlawful.
   **If the Software is prohibited by the laws or regulations of your country or region, you must
   not download, install or use it.**
2.1 **Strictly no commercial use.** The Software is provided for personal, non-commercial use
   only. You must not use it for any commercial purpose, including resale, paid or subscription
   services, bundling, advertising, paid distribution or commercial deployment, and must not
   charge fees or solicit donations under the project's name.
3. The Software is provided **"AS IS" and without any warranty**: no guarantee of connectivity,
   speed, egress location, site availability or anonymity.
4. To the maximum extent permitted by law the **authors are not liable** for any loss; you bear
   all consequences of unlawful or improper use and must indemnify the authors.
5. Obtain builds only from the official channel and verify the signing certificate. Third-party
   repackaged, modified or renamed builds are unrelated to this project.
6. **Downloading, installing, tapping "I have read and agree", connecting, copying, modifying or
   distributing the Software means you have read and accept this document in full.** If you do not
   agree, stop using it and delete all copies.

---

## 1. Definitions

1.1 **"Software"** means the Lumen Android client, the Lumen Windows and Linux desktop client
(single executable, background worker mode and embedded UI), the bundled Go engine binaries and
third-party cores, official packages, and updates, patches and documentation published by the
authors under this project.

1.2 **"Authors"** means the repository owner and contributors (as recorded in commit history),
acting in a personal capacity and **not on behalf of any company, organisation or Cloudflare, Inc.**

1.3 **"You"** means any person or entity that downloads, installs, runs, copies, modifies, merges,
publishes, distributes, sublicenses, sells or otherwise uses the Software. If you use it on behalf
of an organisation you represent that you are authorised to do so and that the organisation is
bound by this document.

1.4 **"Official channel"** means the public Releases page of the project's source repository and
any other location expressly designated there. Downloads from any other site, drive, store, group
or paid plan are not official.

1.5 **"Third-party services"** means services the Software depends on but that are provided
independently by others, including Cloudflare, Inc.'s WARP / MASQUE ingress and device-registration
API, the Android platform, the Windows or Linux operating system and browser used to render the
desktop UI, and any DNS resolver you configure.

1.6 **"Third-party components"** means open-source software bundled with or invoked by the
Software, including `warpscout` (MIT), `mihomo` (GPL-3.0), quic-go, wireguard-go and AndroidX
libraries, each governed by its own license.

---

## 2. Acceptance

2.1 You accept this document in full by downloading, installing, launching, tapping "I have read and
agree", connecting the tunnel, copying, modifying, distributing, forking or otherwise using the
Software.

2.2 You must have full legal capacity in your jurisdiction. **If you are a minor, read this document
with your guardian and have your guardian accept it on your behalf**; otherwise you may not use the
Software.

2.3 If you do not agree to any part of this document you **must not** install or use the Software
and must delete all copies and derivatives.

2.4 Ceasing use or uninstalling terminates the license granted by this document, but **acts already
performed and provisions that by nature survive (Section 17) remain effective**.

2.5 Before use you must confirm for yourself that obtaining, installing and using the Software is
not prohibited or restricted where you are.

---

## 3. Nature of the Software

3.1 The Software is an **open-source client** whose only function is to forward device traffic, at
your instruction, to Cloudflare's official WARP ingress. It contains, bundles and sells no nodes,
subscriptions, dedicated links, shared accounts or proxy service.

3.2 The Authors are **not** a telecommunications operator, network-access provider, VPN provider or
proxy operator, provide no network access, cross-border link or content-delivery service, and hold
no such licence.

3.3 The Software has no account system, does not host your credentials and does not register or
manage third-party accounts on your behalf. The free WARP account it registers is created directly
with Cloudflare under your own initiative; any relationship exists only between you and Cloudflare.

3.4 No agency, partnership, employment, trust, franchise or commercial relationship arises between
you and the Authors. The Authors authorise no one to solicit customers, charge fees or make
commitments under the project's name (see Section 10).

3.5 On Windows the desktop client can optionally change the Windows system proxy settings while
connected and restores the previous settings on disconnect or exit, or create a TUN adapter when
run as administrator. You are responsible for reviewing and, if necessary, restoring your network
settings after use.

---

## 4. Lawful use (core obligation)

4.1 **You judge legality yourself.** The Authors cannot know in which jurisdiction, for what purpose
or on what network you use the Software. You must identify and continuously comply with all laws,
regulations and regulatory requirements applicable to you.

4.2 **Notice on cross-border network access.** Some countries and regions license, register, approve
or restrict international gateway channels, cross-border data transfer and network-access services;
establishing, providing or using such channels without authorisation may be an administrative
violation or even a criminal offence. **The Software is not a licence, exemption or compliance
certificate, and the Authors do not endorse, assist or encourage circumvention of such regulation.**
Check your local rules before use.

4.3 You must also comply with your contracts and network-use policies with carriers, employers,
schools, hotels and cloud providers, your organisation's device and information-security rules, and
third-party terms such as Cloudflare's terms of service and acceptable-use policy. **Any throttling,
disconnection, suspension, disciplinary action or breach of contract resulting from a violation is
your sole responsibility.**

4.4 **Prohibited uses.** You may not use the Software to:
   - intrude into, interfere with or steal data from networks or information systems of others, or
     provide or distribute tools for such activities;
   - distribute unlawful or harmful content, or infringe the reputation, privacy, intellectual
     property or other rights of others;
   - commit fraud, harassment, stalking, doxxing or unlawful surveillance, or evade lawful
     administrative or judicial measures;
   - evade access controls, identity verification, territorial licensing or payment systems lawfully
     imposed by a platform;
   - evade export controls, economic sanctions, embargoes or customs supervision;
   - offer paid services, charge fees, solicit donations, advertise or make any commitment under the
     project's name;
   - commit any other act unlawful where you are.

4.5 The Authors **do not inspect, monitor or interfere with** your traffic or use, and are
technically unable to do so. The Authors nevertheless reserve the right to **stop distributing,
unpublish the repository, remove releases or terminate the project** at any time upon learning of
manifestly unlawful use, receiving a lawful request or facing legal risk, without liability to you.

4.6 **Strictly no commercial use.** You must not use the Software for any commercial purpose,
including resale, paid or subscription services, bundling with paid products, advertising, paid
distribution, commercial deployment or charging fees under the project's name. This restriction is
a term of use and risk allocation; it does not reduce the copyright permissions granted by the MIT
License to the source code (see Section 10.1.1).

4.7 **Local prohibition.** If the laws or regulations of your country or region prohibit or
restrict downloading, installing, using or providing the Software, you must not do so. You are
solely responsible for verifying the legal status of the Software where you are; the Authors grant
no licence, exemption or compliance certificate for any jurisdiction.

---

## 5. Third-party services and availability

5.1 Availability of the Software **depends entirely on third-party services**. Cloudflare may
adjust, throttle, restrict, block or terminate its WARP / MASQUE service and device-registration
API at any time, and may rate-limit or ban your use. The Authors have no control over this and
accept no liability.

5.2 The device-registration and ingress methods used are not interfaces Cloudflare commits to
provide publicly; they may stop working when policies change. **The Authors do not guarantee
availability at any time, on any network or in any region, nor long-term maintainability.**

5.3 Proxied traffic is forwarded through Cloudflare's egress, so Cloudflare can see your source IP,
destination addresses, traffic metadata and timing, and handles them under its own privacy and
acceptable-use policies. **This is inherent to the architecture; the Authors cannot change it and
cannot make any commitment on Cloudflare's behalf.** If you cannot accept this, do not use the
Software.

5.4 Any DNS recursive resolver you configure (Cloudflare, Google, AliDNS, etc.) is operated
independently by its provider, which is responsible for its availability, logging and compliance.

5.5 Any consequence of interruption, change, blocking or data handling by third-party services is
borne by you; the Authors owe no substitute service, migration assistance or compensation.

---

## 6. No warranty

6.1 The Software is provided **"AS IS" and "AS AVAILABLE"**, with all faults. To the maximum extent
permitted by law the Authors **disclaim** all express and implied warranties, conditions and
representations, including merchantability, fitness for a particular purpose, title,
non-infringement, quiet enjoyment, accuracy, absence of viruses or harmful code, uninterrupted
operation, freedom from errors and error correction.

6.2 The Authors **do not warrant** that: a tunnel can be established; its speed, latency, packet
loss, stability or duration; the location, reputation or acceptance of the egress IP by any site;
that any website, app or service is reachable; that per-app routing, DNS selection, endpoint
rotation, speed tests, auto-connect, system-proxy handling or TUN mode work on your device; or that
the Software is compatible with your device, OS build, ROM, browser or security software.

6.3 **The Software is not an anonymity tool.** The Authors do not promise to hide your identity,
location or activity, to defeat tracking, auditing, traffic analysis or regulatory identification,
or to provide any form of non-attributability.

6.4 You must back up your device data, configuration and credentials. The Authors are not liable for
data loss, configuration damage, system abnormality, network disruption or account restriction
caused by use or inability to use the Software.

6.5 Builds obtained outside the official channel may contain malicious code, backdoors, advertising
or third-party SDKs. **Such builds are unrelated to this project and the Authors accept no
responsibility for their safety, legality or consequences** (see Section 9).

---

## 7. Limitation of liability

7.1 To the maximum extent permitted by law, **the Authors and contributors are not liable** for any
**direct, indirect, incidental, special, punitive, exemplary or consequential loss** arising from
the Software, this document or your use of the Software, including loss of profit, revenue,
goodwill, opportunity or expected benefit; loss, corruption or disclosure of data; device failure
or damage; business interruption; cost of substitute services; suspension, blocking or termination
of accounts, domains or services; third-party claims, complaints or investigations; administrative
penalties or criminal proceedings; and any loss from disconnection, IP changes, DNS interference or
third-party policy changes.

7.2 Liability for **direct loss** is likewise excluded to the maximum extent permitted by law; if
such exclusion is held unenforceable, the Authors' aggregate liability is limited to the amount you
actually paid for the Software, which is **zero** because it is provided free of charge.

7.3 Sections 7.1 and 7.2 **do not apply** to liability that cannot lawfully be excluded or limited,
including property loss caused by wilful misconduct or gross negligence, injury to persons, fraud
and other liability that cannot be excluded by agreement.

7.4 These limitations also apply to branch maintainers, contributors and third parties providing
hosting, build or distribution support (each within their role).

7.5 You must **stop use immediately** and preserve evidence once you become aware of a possible
loss; the Authors are not liable for loss increased by your failure to take reasonable mitigation
measures.

---

## 8. Your indemnity

8.1 If any of the following causes the Authors to suffer claims, litigation, arbitration,
administrative penalties, regulatory investigation, platform complaints or other adverse
consequences, **you shall fully indemnify the Authors and hold them harmless**:
   - breach of Section 4 or any applicable law;
   - breach of Cloudflare's or any third party's terms or acceptable-use policy;
   - infringement of third-party intellectual property, reputation, privacy, personal information or
     other rights;
   - making commitments, charging fees, soliciting donations or offering paid services under the
     project's name;
   - modifying, repackaging or distributing the Software without preserving copyright and license
     notices or without complying with open-source license obligations (see Section 10).

8.2 Indemnity covers reasonable **legal fees, court and arbitration costs, travel, notarisation and
appraisal costs and costs of removing adverse effects** actually incurred by the Authors. The
Authors may choose whether and how to defend at your cost; a reasonable settlement amount is deemed
within your indemnity.

8.3 This section **survives** termination of use, uninstallation or termination of this document.

---

## 9. Security and distribution channels

9.1 **Only the official channel.** Only builds published through the official channel defined in
1.4 are built by the Authors. Any "Lumen" found in app stores, cloud drives, forums, groups or paid
subscriptions that does not point to the official channel is not an official release.

9.2 **Verify the signature.** The signing certificate SHA-256 fingerprint of official release
builds is:
   `E9:CF:AB:65:43:9E:8F:4D:DC:53:35:A2:0A:EC:16:41:9A:C5:93:27:CA:5D:24:96:60:A1:89:DC:2F:02:F8:36`
   Builds with a different fingerprint are **not** published by the Authors; do not install them.

9.3 Sideloading APKs and running unsigned executables carry inherent risk: the system does not vet
the source and files may be replaced, injected or downgraded. Evaluate the risk to your device and
data yourself and bear the consequences.

9.4 You may not: remove or forge signatures, names, icons or copyright notices of the Software;
publish tampered builds under the project's name; bundle the Software with paid plans, advertising
or analytics SDKs; or request or hold others' WARP credentials, private keys or device tokens.

9.5 Report vulnerabilities through the repository's Security Advisories or privately; **do not post
reproducible attack details, other people's credentials or logs containing personal information in
public issues.**

---

## 10. Intellectual property and trademarks

10.1 The source code is licensed under the **MIT License** (full text in `LICENSE`). MIT grants
copyright permissions only and **does not grant** trademark, name, logo, domain or patent rights or
any official status.

10.1.1 **Relationship with MIT.** This document **does not modify, reduce or add conditions to** the
copyright permissions MIT grants you in the source code; where they conflict within the scope of
copyright licensing, MIT prevails. The other provisions (lawful use, warranty disclaimer, liability
allocation, indemnity) apply independently as terms on use and risk allocation, not as license
conditions.

10.2 The names "Lumen", its Chinese name, and the project icon and visual identity are **not
licensed** under MIT. Without the Authors' written permission you may not use them for your
products, services, domains, app names, promotional material or community identifiers, nor imply
that your build is official, endorsed by or affiliated with the Authors.

10.3 **The Authors make no representation** that the "Lumen" name or marks are registrable, available
or non-infringing in any jurisdiction. If a rights holder objects or claims rights, the Authors may
rename, replace marks or stop using the name without compensation to you.

10.4 Cloudflare, WARP, WireGuard, Android, Google, Microsoft, Edge and Chrome are trademarks of
their respective owners. **This project has no affiliation, partnership, sponsorship or endorsement
with Cloudflare, Inc., the WireGuard project, Google LLC or Microsoft Corporation**, and has not
received their certification. You may not claim such authorisation under the project's name.

10.5 The Software includes third-party open-source components (vendored quic-go, wireguard-go,
AndroidX components, `warpscout` under MIT, `mihomo` under GPL-3.0). Their license terms belong to
their respective owners. When you distribute the Software, especially binary packages, you must
keep the corresponding copyright notices, license texts and NOTICE files and comply with the
Apache-2.0, BSD, MIT and GPL-3.0 obligations. **The legal consequences of failing to meet
open-source license obligations are yours.**

10.6 If you believe this project infringes your rights, contact the Authors through the repository
issues or security channel with the basis of your claim; substantiated notices will be handled
promptly (modification, attribution, replacement or removal).

---

## 11. Contributions and forks

11.1 By submitting issues, pull requests, patches, documentation or other material you represent
that you hold the necessary rights or authorisation and agree to license it to the project and all
downstream users under the **MIT License** without additional restrictions.

11.2 The Authors may accept, modify, reject or remove any contribution at their discretion without
reason and without compensation.

11.3 If you fork, modify or publish a derivative of the Software, **you bear sole responsibility
for it**. You must retain original copyright notices and license texts, clearly mark your changes,
and must not use the names or marks in Section 10.2 to imply official status.

11.4 The Authors do not evaluate or endorse the functionality, security or legality of any fork,
derivative or third-party patch.

---

## 12. Privacy and data

12.1 The Software **collects no** analytics, advertising identifiers, device fingerprints or crash
reports, **bundles no** third-party analytics or advertising SDKs and **does not report** usage.

12.2 Application logs are kept only in device memory (about 300 entries) and vanish on disconnect
or process exit; sensitive fields such as `token=` and `password=` are redacted before storage.
`allowBackup=false`, so application data does not enter system backups. On Windows the desktop
engine stores its WARP account, settings, scan cache and a local API token in the data directory
(`%APPDATA%\Lumen` by default) on your own machine only.

12.3 Note, however, that **proxied traffic passes through Cloudflare**, which can see source IP,
destinations and traffic metadata (Section 5.3); DNS queries inside the tunnel are sent as cleartext
UDP and handled by the resolver you select. **The Software provides no anonymity and no resistance
to traffic analysis.**

12.4 If you export and publish logs (for example in an issue) they may contain device model, OS
version, carrier, IP addresses and timestamps. **Publishing is your own decision and you are
responsible for the resulting processing of personal information**; redact them first.

12.5 Information you voluntarily provide in the repository, issues or discussions is publicly
visible under GitHub's rules; the Authors handle it through the platform and make no further
commitments.

---

## 13. Export control and sanctions

13.1 You must ensure that obtaining, using, copying and distributing the Software complies with
applicable export-control, economic-sanctions and embargo rules, including those of your location
and third countries.

13.2 You may not supply the Software to sanctioned countries, regions, parties or end uses, nor use
it for controlled weapons of mass destruction, missile, nuclear, chemical or biological
applications, or any prohibited military end use.

13.3 All consequences of a breach (including customs detention, account freezing, administrative
penalties or criminal prosecution) are yours.

---

## 14. Content and territorial restrictions

14.1 Third-party content, services and platforms you access through the Software are governed by
their own terms, copyright, territorial licensing and access restrictions. **The Software grants
you no content rights and does not excuse compliance with third-party terms.**

14.2 Liability and consequences from cross-region access, access to copyrighted content, breach of
third-party terms or circumvention of payment and licensing mechanisms are yours.

---

## 15. Changes, effect and termination

15.1 The Authors may modify the Software, documentation and this document at any time. Revised text
is published in the repository with a version and effective date; material changes will be
highlighted in the README or release notes where practicable.

15.2 Changes take effect on publication. **Continued use after a change constitutes acceptance**;
if you do not accept, stop using the Software and delete all copies.

15.3 The Authors may at any time **stop maintaining, stop distributing, unpublish the repository or
terminate the project** without prior notice and without liability. Keep copies of the versions and
build environments you need.

15.4 If any provision is held invalid, unlawful or unenforceable, **the remaining provisions remain
in effect** and the invalid provision is narrowed to the minimum extent necessary to give effect to
its original intent.

15.5 Failure or delay in exercising any right **is not a waiver**; exercising one right does not
prevent exercising others.

15.6 This document and `LICENSE` form the **entire agreement** between you and the Authors
regarding the Software and supersede prior statements, promotions or commitments. Rights not
expressly granted are reserved.

15.7 The Authors may assign their rights and obligations to a successor of the project (for example
a transfer or repository migration); you may not assign yours.

15.8 Section headings are for convenience only and do not affect interpretation.

---

## 16. Governing law and dispute resolution

16.1 The formation, validity, interpretation, performance and dispute resolution of this document
are governed by the **laws of the People's Republic of China** (excluding conflict-of-law rules).

16.2 Disputes arising from this document or the Software shall first be negotiated in good faith;
if no agreement is reached within **30 days** of written notice by one party, either party may
bring proceedings before the **competent people's court at the Authors' principal place of
business**.

16.3 Where mandatory rules of your local law (for example consumer or personal-information
protection) grant you greater protection or mandatorily fix jurisdiction, those rules prevail;
this document does not exclude rights that cannot lawfully be excluded.

16.4 This document does not govern disputes between you and Cloudflare or any other third party,
which are resolved under their own terms.

---

## 17. Survival and contact

17.1 **Survival.** Sections 3 (Nature of the Software), 4 (Lawful use, including 4.6 and 4.7), 6
(No warranty), 7 (Limitation of liability), 8 (Your indemnity), 10 (Intellectual property), 13
(Export control) and 16 (Governing law) **survive** termination of this document or of your use.

17.2 **No third-party beneficiaries.** Except as expressly stated, this document creates no rights
for third parties.

17.3 **Contact.** Questions about the terms may be raised through GitHub Issues (do not post
personal information, credentials or full logs); security vulnerabilities through Security
Advisories or privately; infringement notices with the basis of the claim and specific links.
Project links and contact details are also shown in the app's About screen.

17.4 The latest version published in the repository prevails; historical versions are available in
the commit history.