# 免责声明与使用条款

**版本**：1.0
**生效日期**：2026 年 12 月 9 日
**适用对象**：Lumen（以下简称「本软件」），包括本仓库内的 Android 客户端源码、预编译引擎库（`liblumenengine.so`）、官方发布的安装包（APK）、文档与示例。

> 本文件是本项目就软件性质、合法使用、担保排除、责任分配与风险提示作出的**完整声明**。README 中的「免责声明」章节仅为本文件的摘要；两者不一致时，以本文件为准。本文件为中文写就，英文版本（[附录 A](#附录-a--english-courtesy-translation)）仅为阅读便利，中文版本为准。
>
> 本文件不构成对任何具体情形、任何司法辖区的法律意见。你对自身行为的合法性判断，应自行咨询有执业资格的律师。

---

## 一分钟摘要

以下六条不具独立效力，只为让你在三十秒内知道这份文件在说什么：

1. Lumen 是**客户端软件**，不是 VPN 服务、不是代理服务，不卖节点、不卖订阅、不运营任何网络接入业务；出口由 Cloudflare WARP 提供，本项目对其没有任何控制力。
2. **是否可以使用、在何处使用，由你自己判断并承担全部后果。** 部分司法辖区对跨境网络接入、国际联网信道实行许可、备案或限制管理，未经许可建立或使用此类信道可能构成违法。
3. 软件**按「现状」提供，不作任何担保**：不保证连得上、不保证速度、不保证 IP 归属、不保证任何网站可访问、不保证匿名。
4. 在适用法律允许的最大范围内，**作者不承担赔偿责任**；你因违法或不当使用引发的索赔、处罚与纠纷，由你自行承担，并应赔偿作者因此受到的损失。
5. 只从**官方渠道**获取安装包并核对签名指纹；第三方二次打包、加壳或改名的版本与本项目无关。
6. **下载、安装、点击「同意」、连接隧道、复制、修改、分发本软件，任一行为即视为你已完整阅读并接受本文件全部条款。** 如不同意，请立即停止使用并删除全部副本。

---

## 一、定义

1.1 **「本软件」**：指本仓库发布的 Lumen Android 客户端、随附的 Go 引擎二进制、官方渠道提供的安装包，以及作者以本项目名义发布的更新、补丁与文档。

1.2 **「作者」**：指本项目仓库所有者及代码贡献者（以提交记录为准），在本文件中合称「作者」；作者以个人身份维护本项目，**不代表任何公司、机构或 Cloudflare, Inc.**

1.3 **「你」**：指任何下载、安装、运行、复制、修改、合并、发布、分发、再许可、销售或以其他方式使用本软件的自然人、法人或非法人组织。你代表某一组织使用本软件的，视为你已获得该组织授权，并由该组织承担本文件项下义务。

1.4 **「官方渠道」**：指 GitHub 仓库 `github.com/looomix/lumen-app` 的 Releases 页面，及作者在该仓库内明确指明的其他地址。除此之外的任何下载站、网盘、应用商店、社群转发、付费套餐，均非官方渠道。

1.5 **「第三方服务」**：指本软件运行所依赖、但由第三方独立提供的服务，包括但不限于 Cloudflare, Inc. 的 WARP / MASQUE 接入与设备注册接口、Android 系统能力、以及你可选配置的 DNS 递归解析服务。

---

## 二、接受与同意

2.1 你实施下列任一行为，即表示你已**完整阅读、理解并同意**本文件全部条款，并愿意受其约束：下载、安装、启动、点击「我已阅读并同意」、连接隧道、复制、修改、分发、fork 本仓库，或以其他方式使用本软件。

2.2 你应具备与你所在司法辖区相适应的完全民事行为能力。**未满 18 周岁（或你所在地规定的成年年龄）的，应在监护人陪同下阅读本文件，并由监护人代为同意**；无监护人同意的，不得使用本软件。

2.3 若你不同意本文件任何条款，你**不得**安装或使用本软件，并应立即停止使用、删除全部副本（含你分发给他人的副本）及衍生物。

2.4 你停止使用或卸载本软件，即终止本文件对你的授权；但**已经发生的使用行为、以及性质上应当继续有效的条款（见第十六条），不因终止而失效**。

2.5 你在使用本软件前，应自行确认：本软件在你所在司法辖区的获取、安装与使用不违反当地法律；若当地法律禁止或限制此类软件，你应立即停止使用。

---

## 三、软件性质：我们不是服务提供者

3.1 本软件是一个**开源客户端**，唯一功能是把设备流量按你的指示转发至 Cloudflare 官方的 WARP 入口。它不包含、不内置、不销售任何节点、订阅、专线、共享账号或代理服务。

3.2 作者**不是**电信业务经营者、网络接入服务提供者、VPN 服务提供者或代理服务运营者，不提供任何形式的网络接入、跨境链路或内容分发服务，亦不因此取得任何经营资质。

3.3 本软件不建立任何账号体系，不托管你的账号凭据，不代你注册或管理第三方账号。你与 Cloudflare 之间的服务关系（如有）仅存在于你与 Cloudflare 之间。

3.4 你与作者之间**不构成**代理、合伙、雇佣、信托、特许经营或任何形式的商业合作关系。作者未授权任何人以本项目名义招揽客户、收取费用或作出承诺（见第十条）。

---

## 四、合法合规使用（本文件最核心的义务）

4.1 **合法性由你自行判断。** 作者无法知悉、也无法判断你在哪个司法辖区、以何种目的、在何种网络环境下使用本软件。你应自行确认并持续遵守所有适用于你的法律、法规、规章与监管要求。

4.2 **特别提示：跨境网络接入的许可管理。** 部分国家和地区对国际联网信道、跨境数据传输、网络接入服务实行许可、备案、审批或限制管理；未经许可自行建立、提供或使用此类信道，可能构成行政违法甚至刑事犯罪。**本软件不构成任何形式的许可、豁免或合规证明；作者不因提供本软件而认可、协助或鼓励任何规避上述管理的行为。** 你应在使用前自行查询当地现行规定。

4.3 你应同时遵守：你与运营商、单位、学校、酒店、云服务商之间的合同与网络使用政策；你所在组织的设备与信息安全管理制度；以及第三方服务（尤其是 Cloudflare）的服务条款与可接受使用政策。**违反上述任一规定导致的限速、断网、封号、纪律处分或违约责任，由你自行承担。**

4.4 **禁止用途。** 你不得将本软件用于下列任何目的：
   - 非法侵入他人网络、干扰他人网络或信息系统的正常功能、窃取网络数据，或提供、传播专门用于上述活动的程序与工具；
   - 传播违法和不良信息，侵害他人名誉、隐私、知识产权或其他合法权益；
   - 欺诈、骚扰、跟踪、人肉搜索、非法监控，或规避依法作出的行政、司法措施；
   - 规避平台依法实施的访问控制、身份核验、地域授权或付费机制；
   - 规避出口管制、经济制裁、禁运或海关监管；
   - 以本项目名义对外提供有偿服务、收取费用、募捐、投放广告或作出任何承诺；
   - 任何其他违反你所在地法律的行为。

4.5 作者**不审查、不监控、不干预**你的流量与用途，也无能力这样做。但作者保留在知悉明显违法使用、收到合法请求或面临法律风险时，**随时停止分发、下架仓库、删除发布物或终止项目**的权利，且不因此对你承担任何责任。

---

## 五、第三方服务与可用性

5.1 本软件的可用性**完全取决于第三方服务**。Cloudflare 可随时调整、限速、限制、封锁或终止其 WARP / MASQUE 服务与设备注册接口，也可能因你的使用行为触发其风控、限流或封禁。作者对此无任何控制力，也不承担任何责任。

5.2 本软件所使用的设备注册与接入方式，并非 Cloudflare 对外承诺的公开、稳定接口，可能随其策略调整而失效。**作者不保证本软件在任何时间、任何网络、任何地区可用，也不保证其长期可维护。**

5.3 被代理的流量由 Cloudflare 出口转发，Cloudflare 因此可见你的源 IP、目标地址、流量元数据与时间特征，并按其隐私政策与可接受使用政策处理。**这是该架构的固有属性，作者无法改变，也不能代 Cloudflare 作出任何承诺。** 如你不能接受这一点，请不要使用本软件。

5.4 你可选配的 DNS 递归解析服务（如 Cloudflare、Google、阿里等）由相应提供方独立运营，其可用性、日志策略与合规性由该提供方负责。

5.5 第三方服务的中断、变更、封禁或数据处置所引发的任何后果，均由你自行承担；作者不承担替代服务、迁移协助或补偿义务。

---

## 六、无担保

6.1 本软件按**「现状」与「现有可用」**（AS IS / AS AVAILABLE）提供，并附一切瑕疵。在适用法律允许的最大范围内，作者**明确排除**任何明示或默示的担保、条件与陈述，包括但不限于：适销性、特定用途适用性、所有权、不侵权、安静享用、准确性、无病毒或其他有害代码、不中断、无错误、错误可修复。

6.2 作者**不保证**：隧道能够建立；连接的速度、延迟、丢包、稳定性或持续性；出口 IP 的归属地、纯净度或是否被目标站点接受；任何特定网站、应用或服务可访问；分应用代理、DNS 选择、入口切换、测速、开机自连等功能在你设备上生效；本软件与你的设备、系统版本、ROM 或安全软件兼容。

6.3 **本软件不是匿名工具。** 作者不承诺隐藏你的身份、位置或行为，不承诺规避追踪、审计、流量分析或监管识别，也不承诺提供任何形式的「不可归因性」。

6.4 你应自行备份设备数据、配置与凭据。作者不对因使用或无法使用本软件导致的数据丢失、配置损坏、系统异常、账号受限承担责任。

6.5 你从非官方渠道获得的安装包，可能被植入恶意代码、后门、广告或第三方 SDK。**此类版本与本项目无关，作者不对其安全性、合法性及后果承担任何责任**（见第九条）。

---

## 七、责任限制

7.1 在适用法律允许的最大范围内，**作者与贡献者不对**因本软件、本文件或你的使用行为引起的任何**直接、间接、附带、特殊、惩罚性、示范性或后果性损失**承担责任，包括但不限于：利润、收入、商誉、机会、预期收益的损失；数据丢失、损坏或被披露；设备故障或损坏；业务中断；替代服务的采购成本；账号、域名或服务被限制、封禁、注销；第三方索赔、投诉或调查；行政处罚或刑事追诉；以及任何因连接中断、IP 变更、DNS 污染、第三方策略调整造成的损失。

7.2 对于**直接损失**，在适用法律允许的最大范围内，作者亦不承担赔偿责任；若该排除被有管辖权的机关认定不可执行，则作者的累计赔偿责任以你为使用本软件**实际支付的金额**为上限——本软件免费提供，故该上限为零。

7.3 第 7.1、7.2 条**不适用于**法律强制不得排除或限制的责任，包括但不限于：故意或重大过失造成的财产损失；造成他人人身损害的责任；欺诈；以及依法不得以约定排除的其他责任。

7.4 上述限制与排除，同样适用于作者的分支维护者、贡献者、以及为本项目提供托管、构建、分发支持的第三方（在其各自职责范围内）。

7.5 你应在知悉可能发生损失时**立即停止使用**并保留证据；因你未采取合理减损措施而扩大的损失，作者不承担责任。

---

## 八、你的赔偿责任

8.1 因你（含你授权使用本软件的人）出现下列情形，导致作者遭受索赔、诉讼、仲裁、行政处罚、监管调查、平台投诉或其他不利后果的，**你应全额赔偿并使作者免责**：
   - 违反第 4.1–4.5 条或任何适用法律；
   - 违反 Cloudflare 或任何第三方的服务条款、可接受使用政策；
   - 侵害第三方的知识产权、名誉权、隐私权、个人信息权益或其他权利；
   - 以本项目名义对外作出承诺、收费、募捐或提供有偿服务；
   - 修改、二次打包、分发本软件时未保留版权与许可声明，或未履行开源许可义务（见第十条）。

8.2 赔偿范围包括作者实际支出的**合理律师费、诉讼费、仲裁费、差旅费、公证与鉴定费、以及为消除影响所支出的费用**。作者有权自行选择是否抗辩、如何抗辩，抗辩费用由你承担；作者选择和解的，和解金额视为你的赔偿范围（以合理为限）。

8.3 本条在你停止使用、卸载本软件或本文件终止后**继续有效**。

---

## 九、安全与分发渠道

9.1 **官方渠道唯一。** 只有第 1.4 条定义的官方渠道发布的安装包才由作者构建。任何应用市场、网盘、论坛、社群、付费订阅中的「Lumen」，除非以官方渠道链接指向，否则均非官方发布。

9.2 **请核对签名。** 官方 Release 安装包的签名证书 SHA-256 指纹为：
   `E9:CF:AB:65:43:9E:8F:4D:DC:53:35:A2:0A:EC:16:41:9A:C5:93:27:CA:5D:24:96:60:A1:89:DC:2F:02:F8:36`
   指纹不一致的安装包，**不是**作者发布的版本，请勿安装。

9.3 侧载（sideload）APK 本身存在风险：系统不会为你做来源审查，安装包可能被替换、被注入或被降级攻击。你应自行评估设备与数据的风险，并自行承担后果。

9.4 你不得：移除或伪造本软件的签名、名称、图标、版权声明；以本项目名义发布篡改版本；将本软件与收费套餐、广告 SDK、统计 SDK 捆绑分发；向他人索取或代为保管 WARP 凭据、私钥或设备令牌。

9.5 发现安全漏洞的，请通过仓库的 Security Advisories 或私下渠道告知作者；**不要在公开 Issue 中粘贴可复现的攻击细节、他人凭据或含个人信息的日志。**

---

## 十、知识产权与商标

10.1 本软件的源代码依 **MIT 许可证**授权（全文见仓库根目录 `LICENSE`）。MIT 仅授予著作权层面的许可，**不授予**商标权、名称权、标识权、域名权、专利权或任何形式的官方身份认可。

10.1.1 **与 MIT 许可证的关系。** 本文件**不修改、不削减、不附加** MIT 许可证就源代码授予你的任何著作权权限；两者在著作权许可范围内发生冲突时，以 MIT 许可证为准。本文件的其他条款（合法使用、担保排除、责任分配、赔偿义务）独立于许可证适用，属于使用行为与风险分配的约定，而非许可条件。

10.2 「Lumen」「流光网络」及本项目图标、界面视觉识别，**不随 MIT 许可证授权**。未经作者书面许可，你不得将其用于你的产品、服务、域名、应用名称、宣传物料或社群标识，也不得以之暗示你发布的版本是官方版本、经作者背书或与作者存在合作。

10.3 **作者不就「Lumen」名称、标识在任何司法辖区的可注册性、可用性或无侵权性作出任何保证。** 若第三方权利人提出异议或主张，作者可自行决定更名、替换标识或停止使用该名称，你不得因此向作者主张任何补偿。

10.4 Cloudflare、WARP、WireGuard、Android、Google 等名称与商标归各自权利人所有。**本项目与 Cloudflare, Inc.、WireGuard 项目、Google LLC 均无隶属、合作、赞助或背书关系**，亦未获得其认证或担保。你不得以本项目名义声称获得上述权利人的授权。

10.5 本软件包含第三方开源组件（如 vendored quic-go、wireguard-go 及 AndroidX 组件），其许可条款归各组件权利人。你分发本软件（尤其是二进制安装包）时，应自行保留相应版权声明、许可文本与 NOTICE 文件，履行 Apache-2.0、BSD、MIT 等许可证的义务。**未履行开源许可义务的法律后果由你自行承担。**

10.6 若你认为本项目侵犯了你的合法权利，请通过仓库 Issue 或 Security 渠道联系作者并说明权利基础；作者将在核实后及时处理（修改、署名、替换或下架）。

---

## 十一、贡献与分支

11.1 你向本仓库提交 Issue、Pull Request、补丁、文档或任何素材，即表示：你拥有该内容的合法权利或已获得充分授权；你同意将其以 **MIT 许可证**授权给本项目及所有下游使用者，且不附加任何额外限制。

11.2 作者可自行决定采纳、修改、拒绝或删除任何贡献，无需说明理由，亦不承担任何补偿义务。

11.3 你 fork、修改或以本软件为基础发布衍生版本的，**该衍生版本的全部责任由你自行承担**。你应保留原始版权声明与许可文本，明确标注修改内容，并不得使用第 10.2 条所述的名称与标识暗示官方身份。

11.4 作者不对任何分支、衍生版本、第三方补丁的功能、安全性、合法性作出评价或背书。

---

## 十二、隐私与数据

12.1 本软件**不收集**分析数据、广告标识、设备指纹或崩溃报告，**不内置**第三方统计或广告 SDK，**不上报**使用行为。

12.2 应用日志仅保存在设备内存（上限约 300 条），断开连接或结束进程即消失；写入前会对 `token=`、`password=` 等敏感字段做脱敏处理。`allowBackup=false`，应用数据不进入系统备份。

12.3 但请注意：**被代理的流量经过 Cloudflare**，Cloudflare 可见源 IP、目标地址与流量元数据（见第 5.3 条）；隧道内 DNS 查询以明文 UDP 发出并由所选递归服务器处理。**本软件不提供匿名性或抗流量分析能力。**

12.4 你主动导出并公开日志（如提交 Issue）时，日志中可能包含设备型号、系统版本、运营商、IP、时间戳等信息。**公开行为由你自行决定，相关个人信息处理责任由你承担**；请自行删改后再发布。

12.5 你在 GitHub 仓库、Issue、Discussion 中主动提供的信息，将按 GitHub 平台规则公开可见，作者按平台机制处理，不作额外承诺。

---

## 十三、出口管制与制裁

13.1 你应确保本软件的获取、使用、复制与分发不违反适用的出口管制、经济制裁与禁运规定，包括你所在地及第三国的相关规定。

13.2 你不得向受制裁的国家、地区、主体或最终用途提供本软件，不得将本软件用于受管制的大规模杀伤性武器、导弹、核、生化相关用途，或任何依法禁止的军事最终用途。

13.3 违反本条导致的任何后果（含清关扣留、账户冻结、行政处罚、刑事追诉），由你自行承担。

---

## 十四、内容与地区限制

14.1 你通过本软件访问的第三方内容、服务与平台，其条款、版权、地区授权与访问限制由相应权利人决定。**本软件不授予你任何内容授权，也不免除你遵守第三方条款的义务。**

14.2 因跨地区访问、访问受版权保护的内容、违反第三方服务条款、或规避付费与授权机制而产生的责任与后果，由你自行承担。

---

## 十五、条款变更、效力与终止

15.1 作者可随时修改本软件、文档与本文件。修改后的文本将在仓库内公布并标注版本与生效日期；涉及你重大权利义务的变更，作者将尽量在 README 或 Release Notes 中提示。

15.2 修改自公布之日起生效。**你在变更后继续使用本软件的，视为接受变更后的条款**；不接受的，应停止使用并删除全部副本。

15.3 作者可随时**停止维护、停止分发、下架仓库或终止项目**，无需事先通知，亦不对你承担任何责任。你应自行保存所需版本的副本与构建环境。

15.4 本文件部分条款被认定无效、不合法或不可执行的，**不影响其余条款的效力**；该无效条款应在最小必要范围内被限缩解释，以最大程度实现其原意。

15.5 作者未行使或迟延行使本文件项下任何权利，**不构成对该权利的放弃**；作者行使某一权利，不妨碍其行使其他权利。

15.6 本文件与 `LICENSE` 共同构成你与作者之间就本软件的**完整协议**，取代此前的任何说明、宣传或承诺。作者未在本文件中明示授予的权利，均予保留。

15.7 作者可将本文件项下的权利与义务整体转让给本项目的继受人（如项目移交、仓库迁移）；你不得转让本文件项下的权利义务。

15.8 条款标题仅为阅读便利，不影响条款解释。

---

## 十六、适用法律与争议解决

16.1 本文件的订立、效力、解释、履行与争议解决，适用**中华人民共和国法律**（不含冲突法规则）。

16.2 因本文件或本软件产生的争议，双方应先友好协商；自一方书面提出之日起 **30 日**内未达成一致的，任一方可向**作者主要办事机构所在地有管辖权的人民法院**提起诉讼。

16.3 若你所在地的强制性法律规定（例如消费者保护、个人信息保护领域的强制性规范）为你提供更优保护，或对管辖另有强制规定，则从其规定；本文件不排除你依法不得被排除的权利。

16.4 本文件不适用于你与 Cloudflare 或任何第三方之间的争议，该等争议应依其各自条款解决。

---

## 十七、其他与联系方式

17.1 **存续条款。** 第三条（软件性质）、第六条（无担保）、第七条（责任限制）、第八条（你的赔偿）、第十条（知识产权与商标）、第十三条（出口管制）、第十六条（适用法律）在本文件终止或你停止使用后**继续有效**。

17.2 **无第三方受益人。** 除本文件另有明确约定外，本文件不赋予任何第三方请求权。

17.3 **联系方式。** 条款疑问请通过 GitHub Issues 提出（请勿粘贴个人信息、凭据或完整日志）；安全漏洞请走 Security Advisories 或私下渠道；权利主张请附权利基础与具体链接。

17.4 本文件以其公布时的最新版本为准；历史版本可通过仓库提交记录查阅。

---

## 附录 A — English Courtesy Translation

> This English text is provided for convenience only. **The Chinese version prevails** in case of any discrepancy.

**Version 1.0 · Effective 9 December 2026 · Applies to Lumen (Android client, bundled Go engine, official APKs and documentation).**

**Summary (non-operative).** Lumen is an open-source *client* for Cloudflare WARP. It is not a VPN or proxy service, sells no nodes or subscriptions, and operates no network access business. Whether you may lawfully use it is your own determination and responsibility; some jurisdictions license or restrict cross-border network access and international gateway channels. The software is provided "AS IS" with no warranty of connectivity, speed, egress location, site availability or anonymity. To the maximum extent permitted by law the authors exclude all liability; you indemnify the authors for claims arising from your unlawful or improper use. Obtain builds only from the official repository and verify the signing certificate. Downloading, installing, accepting, connecting, copying, modifying or distributing the software constitutes acceptance of these terms.

1. **Definitions.** "Software" means this repository's Lumen Android client, bundled engine binaries, official builds, updates and documentation. "Authors" means the repository owner and contributors, acting in a personal capacity and not on behalf of Cloudflare, Inc. or any entity. "You" means any person or entity using the Software in any manner. "Official channel" means the Releases page of `github.com/looomix/lumen-app` and any other location expressly designated there. "Third-party services" means services independently operated by others, including Cloudflare's WARP/MASQUE endpoints and device-registration API, the Android platform, and any DNS resolver you configure.

2. **Acceptance.** Any of the following constitutes full acceptance: downloading, installing, launching, clicking "I agree", connecting the tunnel, copying, modifying, distributing, forking, or otherwise using the Software. You must have full legal capacity; minors require a guardian's consent. If you do not agree, you must not install or use the Software and must delete all copies. Ceasing use terminates your licence but not accrued obligations or the survival provisions.

3. **Nature of the Software.** The Software is a client that forwards device traffic, at your instruction, to Cloudflare's official WARP ingress. It contains and sells no nodes, subscriptions, dedicated links, shared accounts or proxy service. The Authors are not a telecommunications carrier, network access provider, VPN provider or proxy operator, and hold no such licence. The Software has no account system and does not hold your credentials. No agency, partnership, employment, trust or franchise relationship arises between you and the Authors.

4. **Lawful use.** You alone determine and ensure legality in your jurisdiction. **Notice:** some countries and regions license, register, approve or restrict international gateway channels and cross-border network access; establishing, providing or using such channels without authorization may be unlawful, administratively or criminally. The Software is not a licence, exemption or compliance certificate, and the Authors neither endorse nor assist any circumvention of such regulation. You must also comply with your carrier's, employer's, school's and Cloudflare's terms and acceptable-use policies. **Prohibited uses** include: unauthorized intrusion into or interference with networks or information systems; distribution of unlawful content; infringement of others' rights; fraud, harassment, stalking or unlawful surveillance; evading lawful administrative or judicial measures, access controls, identity verification, territorial licensing or paywalls; evading export controls or sanctions; offering paid services, charging fees, soliciting donations or advertising under the project's name; and any other unlawful purpose. The Authors do not inspect or monitor your traffic and are technically unable to do so, but may suspend distribution, unpublish the repository or terminate the project at any time without liability.

5. **Third-party services.** Availability depends entirely on third parties. Cloudflare may change, throttle, restrict, block or terminate its services and registration API at any time, and may rate-limit or ban your use. The registration and ingress methods used are not committed public interfaces and may stop working. Proxied traffic egresses through Cloudflare, which can observe your source IP, destination addresses and traffic metadata under its own policies; this is inherent to the architecture and cannot be changed by the Authors. Third-party outages, changes or data handling are at your own risk; the Authors owe no substitute service, migration assistance or compensation.

6. **No warranty.** The Software is provided "AS IS" and "AS AVAILABLE", with all faults. To the maximum extent permitted by law the Authors disclaim all express and implied warranties, including merchantability, fitness for a particular purpose, title, non-infringement, quiet enjoyment, accuracy, freedom from viruses or harmful code, uninterrupted operation, and error correction. No warranty is given as to connectivity, speed, latency, stability, egress location or reputation, reachability of any site or service, functioning of per-app proxying, DNS selection, endpoint rotation, speed tests or auto-connect, or compatibility with your device, OS build or ROM. **The Software is not an anonymity tool** and provides no concealment from tracking, auditing, traffic analysis or regulatory identification. You are responsible for backing up your data. Builds obtained outside official channels may contain malware, backdoors or advertising SDKs and are unrelated to this project.

7. **Limitation of liability.** To the maximum extent permitted by law, the Authors and contributors are not liable for any direct, indirect, incidental, special, punitive, exemplary or consequential loss, including loss of profit, revenue, goodwill, opportunity or expected benefit; data loss, corruption or disclosure; device failure; business interruption; cost of substitute services; suspension, blocking or termination of accounts, domains or services; third-party claims, complaints or investigations; administrative penalties or criminal proceedings; and any loss arising from disconnection, IP changes, DNS interference or third-party policy changes. Liability for direct loss is likewise excluded; if such exclusion is held unenforceable, aggregate liability shall not exceed the amount you actually paid for the Software (nil, as it is free). These exclusions do not apply to liability that may not lawfully be excluded, including injury to persons, fraud, and intentional misconduct or gross negligence causing property loss. You must mitigate losses once aware of a risk.

8. **Your indemnity.** You shall fully indemnify and hold the Authors harmless against any claim, action, arbitration, administrative penalty, regulatory investigation or platform complaint arising from: your breach of Section 4 or applicable law; your breach of Cloudflare's or any third party's terms; your infringement of intellectual-property, reputation, privacy or personal-information rights; your offering paid services, charging fees or making commitments under the project's name; or your modification, repackaging or distribution of the Software without preserving notices and complying with open-source licences. The indemnity covers reasonable legal fees, court and arbitration costs, travel, notarization, appraisal and remediation costs, and survives termination.

9. **Distribution and security.** Only builds published through the official channel are built by the Authors. Verify the signing certificate SHA-256 fingerprint stated in Section 9.2 of the Chinese text; builds with a different fingerprint are not official. Sideloading carries inherent risk. You may not strip or forge signatures, names, icons or copyright notices, publish tampered builds under the project's name, bundle the Software with paid plans, advertising or analytics SDKs, or request or hold others' WARP credentials or private keys. Report vulnerabilities privately; do not post exploit details or personal data publicly.

10. **Intellectual property.** Source code is licensed under the MIT License (see `LICENSE`); MIT grants copyright permissions only, not trademark, name, logo, domain or endorsement rights. **This document does not modify, limit or add conditions to the copyright permissions granted by MIT; in case of conflict within the scope of copyright licensing, MIT prevails.** The remaining provisions (lawful use, warranty disclaimer, liability allocation, indemnity) apply independently as terms governing use and risk allocation, not as licence conditions. The names "Lumen" and "流光网络", the icon and visual identity are not licensed under MIT and may not be used for your products, services, domains, app names or promotion, nor to imply official status or endorsement. The Authors make no representation that the name is available or non-infringing in any jurisdiction and may rename or discontinue it without compensation. Cloudflare, WARP, WireGuard, Android and Google marks belong to their owners; this project has no affiliation, partnership, sponsorship or endorsement with them. Third-party open-source components remain under their own licences; when distributing binaries you must reproduce the required copyright notices, licence texts and NOTICE files. Rights holders may contact the Authors, who will address substantiated notices promptly.

11. **Contributions and forks.** By submitting issues, pull requests, patches or documentation you represent that you hold the necessary rights and license your contribution to the project and downstream users under MIT without additional restrictions. The Authors may accept, modify, reject or remove contributions at their discretion. You bear sole responsibility for any fork or derivative you publish; you must retain notices, mark modifications, and must not imply official status. The Authors do not endorse any fork.

12. **Privacy.** The app collects no analytics, advertising identifiers, device fingerprints or crash reports and bundles no third-party analytics or advertising SDKs. Logs live only in device memory (about 300 entries), are redacted before writing, and vanish when the process ends; `allowBackup=false`. However, proxied traffic passes through Cloudflare, which can see source IP, destinations and metadata, and DNS queries are sent in cleartext UDP inside the tunnel. If you export and publish logs, they may contain device model, OS version, carrier, IP addresses and timestamps; publishing is your decision and your responsibility. Information you post in the repository is public under GitHub's rules.

13. **Export control and sanctions.** You must ensure that acquisition, use, copying and distribution comply with applicable export-control, sanctions and embargo rules. You may not supply the Software to sanctioned countries, regions, parties or end uses, or use it for prohibited weapons, missile, nuclear, chemical or biological applications, or prohibited military end uses.

14. **Content and territorial restrictions.** Third-party content and services you reach are governed by their own terms and territorial licences. The Software grants no content rights and does not excuse compliance with third-party terms. Consequences of cross-region access, copyright infringement or circumventing paid or licensed access are yours.

15. **Changes, effect and termination.** The Authors may modify the Software, documentation and this document at any time; revised text will be published with a version and effective date, and material changes will be highlighted where practicable. Revisions take effect on publication; continued use constitutes acceptance. The Authors may stop maintaining or distributing the project, unpublish the repository or terminate it without notice or liability. If any provision is held invalid or unenforceable, the remainder stays in effect and the invalid provision is narrowed to the minimum extent necessary. No failure or delay in exercising a right is a waiver. This document and `LICENSE` form the entire agreement and supersede prior statements; rights not expressly granted are reserved. The Authors may assign this document with the project; you may not assign. Headings are for convenience only.

16. **Governing law and disputes.** This document is governed by the laws of the People's Republic of China (excluding conflict rules). Disputes shall first be negotiated in good faith; failing agreement within 30 days of written notice, either party may sue in the competent court at the Authors' principal place of business. Mandatory protections of your local law (e.g. consumer or data-protection rules) prevail where they grant you greater protection or mandatorily fix jurisdiction. Disputes with Cloudflare or other third parties are outside this document.

17. **Survival and contact.** Sections 3, 6, 7, 8, 10, 13 and 16 survive termination. No third-party beneficiary rights are created. Contact the Authors via GitHub Issues (never post credentials or full logs), Security Advisories for vulnerabilities, and with the rights basis for any infringement notice.

---

## 附录 B — App 内首启弹窗建议文本与实现要点

> 免责声明要在**使用发生之前**被看见、被理解、被留痕，才可能被认定为有效同意。《民法典》第四百九十六条要求格式条款提供方以合理方式提示对方注意免除或减轻其责任的条款，未履行提示或说明义务的，对方可以主张该条款不成为合同内容。以下为实现建议。

**B.1 弹窗文本（中文，建议加粗关键句）**

> **Lumen 不是 VPN 服务，也不提供任何代理或网络接入服务。** 它只是把本机流量转发到 Cloudflare 官方 WARP 出口的开源客户端。
>
> 使用前请确认：**你仅在遵守所在地法律法规、运营商与所在组织网络政策、以及 Cloudflare 服务条款的前提下使用本软件，不将其用于任何违法用途；部分地区对跨境网络接入实行许可管理，是否可用由你自行判断并承担全部后果。**
>
> 软件按「现状」提供，不保证可连接、速度、出口地区或任何网站可访问，**也不提供匿名性**；在适用法律允许的最大范围内，作者不承担赔偿责任。
>
> 完整条款见仓库 `DISCLAIMER.md`（版本 1.0）。**点击「我已阅读并同意」即表示你已阅读并接受该文件全部条款。**

**B.2 英文对照**

> **Lumen is not a VPN service and provides no proxy or network-access service.** It is an open-source client that forwards local traffic to Cloudflare's official WARP egress.
>
> Before use, confirm that you will use it only in compliance with applicable laws, your carrier's and organisation's network policies, and Cloudflare's terms; you will not use it for any unlawful purpose. Some jurisdictions license cross-border network access — availability and legality are your determination and responsibility.
>
> The software is provided "AS IS", with no warranty of connectivity, speed, egress location or site availability, and **no anonymity**; to the maximum extent permitted by law the authors accept no liability.
>
> Full terms: `DISCLAIMER.md` (version 1.0). **Tapping "I have read and agree" means you have read and accept all of it.**

**B.3 实现要点（建议按优先级落地）**

1. **版本化同意**：不要只存一个布尔值。建议存 `disclaimerVersion`（如 `1`）、`acceptedAt`（ISO 8601 时间戳）、`appVersion` 与 `termsHash`（条款文本的 SHA-256 前 16 位）。条款升版后强制重新弹窗。
2. **可回看**：设置页「关于」中提供「免责声明全文」入口，指向固定的官方地址（建议用 tag 或 commit 的永久链接，而非 `main` 分支，避免文本漂移）。
3. **不同意即退出**：保持当前 `finishAffinity()` 行为；不要把「不同意」降级为「稍后再说」。
4. **不可只靠 README**：README 可被随时改写，且用户不一定打开。内置全文或内置固定链接，是留下「已提示」证据的最低成本方式。
5. **关键条款加粗 + 单独确认**：对「不是 VPN 服务」「合法性自负」「无担保」「不承担赔偿责任」四项，建议在弹窗内以加粗或独立段落呈现，避免与正文混排导致提示不充分。
6. **不要在弹窗里做过度承诺**：弹窗与 README 的表述必须与软件实际行为一致；宣传口径与实际能力不符，会同时削弱免责条款的效力与可信度。
</content>
